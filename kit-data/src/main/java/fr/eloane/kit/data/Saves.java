package fr.eloane.kit.data;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidClassException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Les sauvegardes d'un portage : parties, meilleurs scores, progression… en binaire, en texte ou
 * sous forme d'objets Java, toutes dans un même dossier au nom du projet.
 *
 * <ul>
 *   <li>Desktop ({@link #desktop(PortConfig)}) : {@code ~/.amiga-ports/<id>/saves}, à côté des
 *       disquettes et des réglages d'affichage du portage ; la propriété système
 *       {@code port.saves.dir} désigne un autre dossier (essais).</li>
 *   <li>Android : {@code PortDisks.saves(context)}, le dossier {@code saves} du stockage privé de
 *       l'application.</li>
 * </ul>
 *
 * <pre>{@code
 * Saves saves = Saves.desktop(config);
 * saves.writeBytes("slot1.sav", state);                       // binaire, tel quel
 * saves.writeText("progress.txt", "level=3");                 // texte UTF-8
 * saves.writeObject("scores.obj", scores);                    // objet Serializable
 *
 * byte[] state = saves.readBytes("slot1.sav").orElse(null);   // vide : pas encore de sauvegarde
 * Scores scores = saves.readObject("scores.obj", Scores.class).orElseGet(Scores::new);
 * }</pre>
 *
 * <p>Un nom peut contenir des sous-dossiers ({@code "slot1/map.bin"}). Il doit être valable sur tous
 * les systèmes : sinon {@link IllegalArgumentException}. Le dossier est créé à la première écriture.
 *
 * <p>Une écriture remplace le fichier d'un coup : si le jeu ou la machine s'arrête au milieu,
 * l'ancienne sauvegarde reste entière.
 */
public final class Saves {

    /** Propriété système qui désigne le dossier des sauvegardes sur desktop. */
    public static final String PROPERTY = "port.saves.dir";
    /** Nom du dossier des sauvegardes, dans le dossier de données du portage. */
    public static final String DIR = "saves";

    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");
    /** Classes de {@code java.lang} acceptées dans un objet relu. */
    private static final Set<String> LANG = Set.of("Object", "String", "Enum", "Number", "Class", "Record",
            "Boolean", "Byte", "Character", "Short", "Integer", "Long", "Float", "Double");

    private final Path dir;

    private Saves(Path dir) {
        this.dir = dir.toAbsolutePath().normalize();
    }

    /** Les sauvegardes d'un portage desktop : {@code ~/.amiga-ports/<id>/saves}. */
    public static Saves desktop(PortConfig config) {
        return desktop(config.id());
    }

    /** Comme {@link #desktop(PortConfig)}, avec l'identifiant du portage ({@link PortConfig#id()}). */
    public static Saves desktop(String id) {
        String other = System.getProperty(PROPERTY);
        return new Saves(other != null && !other.trim().isEmpty() ? Paths.get(other.trim())
                : DataDirs.userDataDir(id).resolve(DIR));
    }

    /** Des sauvegardes dans un dossier explicite (Android, tests…). */
    public static Saves of(Path dir) {
        return new Saves(dir);
    }

    /** Le dossier des sauvegardes ; il n'existe pas forcément encore. */
    public Path dir() {
        return dir;
    }

    /**
     * Le fichier d'une sauvegarde, pour un jeu qui le lit ou l'écrit lui-même. Rien n'est créé.
     *
     * @throws IllegalArgumentException si le nom n'est pas valable sur tous les systèmes
     */
    public Path path(String name) {
        Path p = dir;
        for (String part : name.split("/", -1)) {
            String base = part.split("\\.", 2)[0].trim().toLowerCase(Locale.ROOT);
            boolean valid = !part.isEmpty() && !part.startsWith(".") && !part.endsWith(".")
                    && part.equals(part.trim()) && !RESERVED.contains(base)
                    && part.chars().noneMatch(c -> c < 0x20 || c == 0x7f || "\\:*?\"<>|".indexOf(c) >= 0);
            if (!valid) {
                throw new IllegalArgumentException("nom de sauvegarde invalide : « " + name + " »");
            }
            p = p.resolve(part);
        }
        return p;
    }

    // ------------------------------------------------------------------ binaire

    /** Écrit une sauvegarde binaire, telle quelle. */
    public void writeBytes(String name, byte[] data) throws IOException {
        Path target = path(name);
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), ".save-", ".tmp");
        try {
            try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                ByteBuffer b = ByteBuffer.wrap(data);
                while (b.hasRemaining()) {
                    out.write(b);
                }
                out.force(true); // sur le disque avant de prendre la place de l'ancienne
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Lit une sauvegarde binaire ; vide si elle n'existe pas. */
    public Optional<byte[]> readBytes(String name) throws IOException {
        try {
            return Optional.of(Files.readAllBytes(path(name)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------ texte

    /** Écrit une sauvegarde en texte (UTF-8), sans toucher aux fins de ligne. */
    public void writeText(String name, String text) throws IOException {
        writeBytes(name, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Lit une sauvegarde en texte (UTF-8) ; vide si elle n'existe pas. */
    public Optional<String> readText(String name) throws IOException {
        return readBytes(name).map(b -> new String(b, StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ objets

    /**
     * Écrit un objet par la sérialisation de Java. Sa classe et celles de ses champs doivent
     * implémenter {@link Serializable} ; leur donner un {@code serialVersionUID} fixe, sans quoi une
     * sauvegarde devient illisible dès que la classe change. Préférer une classe ordinaire à un
     * {@code record} si la sauvegarde doit être relue sur Android.
     *
     * @throws IOException si l'objet ou un de ses champs n'est pas sérialisable ; l'ancienne
     *                     sauvegarde n'est alors pas touchée
     */
    public void writeObject(String name, Serializable object) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(object);
        }
        writeBytes(name, bytes.toByteArray());
    }

    /**
     * Lit un objet écrit par {@link #writeObject} ; vide si la sauvegarde n'existe pas.
     *
     * <p>Un fichier de sauvegarde peut venir d'un autre joueur : seules sont acceptées les classes du
     * paquet de {@code type} et de ses sous-paquets, celles des paquets de {@code others}, et les
     * types courants de Java (nombres, chaînes, tableaux, énumérations, {@code java.util},
     * {@code java.math}, {@code java.time}).
     *
     * @param type   classe attendue
     * @param others une classe de chaque autre paquet du jeu présent dans la sauvegarde
     * @throws IOException si la sauvegarde est abîmée, d'une autre version de la classe, d'un autre
     *                     type, ou contient une classe non acceptée
     */
    public <T> Optional<T> readObject(String name, Class<T> type, Class<?>... others) throws IOException {
        List<String> packages = new ArrayList<>();
        packages.add(packageOf(type.getName()));
        for (Class<?> c : others) {
            packages.add(packageOf(c.getName()));
        }
        try (InputStream file = Files.newInputStream(path(name));
             ObjectInputStream in = new SafeObjectInput(new BufferedInputStream(file), type.getClassLoader(), packages)) {
            Object o = in.readObject();
            if (!type.isInstance(o)) {
                throw new IOException(name + " : " + (o == null ? "null" : o.getClass().getName())
                        + " au lieu de " + type.getName());
            }
            return Optional.of(type.cast(o));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (ClassNotFoundException | RuntimeException e) {
            throw new IOException(name + " : sauvegarde illisible (" + e + ")", e);
        }
    }

    /** Refuse toute classe étrangère au jeu avant de la charger. */
    private static final class SafeObjectInput extends ObjectInputStream {
        private final ClassLoader loader;
        private final List<String> packages;

        SafeObjectInput(InputStream in, ClassLoader loader, List<String> packages) throws IOException {
            super(in);
            this.loader = loader;
            this.packages = packages;
        }

        @Override
        protected Class<?> resolveClass(ObjectStreamClass desc) throws IOException, ClassNotFoundException {
            String name = desc.getName();
            if (!accepted(name)) {
                throw new InvalidClassException(name, "classe non acceptée dans une sauvegarde");
            }
            try {
                return Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                return super.resolveClass(desc); // types primitifs, classe du JDK demandée en racine
            }
        }

        @Override
        protected Class<?> resolveProxyClass(String[] interfaces) throws IOException {
            throw new InvalidClassException("proxy non accepté dans une sauvegarde");
        }

        private boolean accepted(String name) {
            if (name.startsWith("[")) {
                String item = name.substring(name.lastIndexOf('[') + 1);
                return !item.startsWith("L") || accepted(item.substring(1, item.length() - 1));
            }
            String pkg = packageOf(name);
            if (pkg.isEmpty()) { // types primitifs, ou jeu sans paquet
                return packages.contains("") || Set.of("boolean", "byte", "char", "short", "int", "long",
                        "float", "double", "void").contains(name);
            }
            return switch (pkg) {
                case "java.lang" -> LANG.contains(name.substring(pkg.length() + 1));
                case "java.util", "java.math", "java.time" -> true;
                default -> !pkg.startsWith("java.") && packages.stream()
                        .anyMatch(p -> !p.isEmpty() && (pkg.equals(p) || pkg.startsWith(p + ".")));
            };
        }
    }

    private static String packageOf(String className) {
        int dot = className.lastIndexOf('.');
        return dot < 0 ? "" : className.substring(0, dot);
    }

    // ------------------------------------------------------------------ gestion

    /** Vrai si la sauvegarde existe. */
    public boolean exists(String name) {
        return Files.isRegularFile(path(name));
    }

    /** Date de la dernière écriture ; vide si la sauvegarde n'existe pas. */
    public Optional<Instant> modified(String name) throws IOException {
        try {
            return Optional.of(Files.getLastModifiedTime(path(name)).toInstant());
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    /** Efface une sauvegarde ; rend faux si elle n'existait pas. */
    public boolean delete(String name) throws IOException {
        Path p = path(name);
        return Files.isRegularFile(p) && Files.deleteIfExists(p);
    }

    /** Les noms de toutes les sauvegardes, sous-dossiers compris ({@code "slot1/map.bin"}), triés. */
    public List<String> list() throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> !p.getFileName().toString().startsWith(".")).filter(Files::isRegularFile)
                    .map(p -> dir.relativize(p).toString().replace('\\', '/'))
                    .sorted().collect(Collectors.toList());
        }
    }

    @Override
    public String toString() {
        return "Saves[" + dir + "]";
    }
}
