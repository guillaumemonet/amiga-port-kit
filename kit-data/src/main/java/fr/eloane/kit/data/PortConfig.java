package fr.eloane.kit.data;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Le fichier {@code config_adf.json} d'un portage (modèle : {@code ports/template/config_adf.json},
 * schéma : {@code schema/config_adf.schema.json}).
 *
 * <pre>{@code
 * {
 *   "game": "Demo Game",
 *   "id": "demo-game",                       // facultatif : déduit de "game"
 *   "render3d": false,                             // facultatif : le jeu dessine en 3D (résolution dans les Options)
 *   "gpu2d": false,                                // facultatif : la 2D aussi sur GPU (rendu et éclairage dans les Options)
 *   "edition": "Disquettes",                       // facultatif : nom de cette édition (par défaut "game")
 *   "editions": ["config_cd.json"],                // facultatif : autres éditions acceptées (voir PortEditions)
 *   "data": {
 *     "required": true,
 *     "format": "ADF",                             // "ADF" ou "none" (jeu sans disquette)
 *     "localImport": true,
 *     "disks": [                                   // facultatif : sans liste, tout ADF valide convient
 *       { "id": "disk1", "label": "Disque 1", "sha256": ["…"], "volume": "DEMO1",
 *         "bootId": "DOS", "files": ["c/demo"], "optional": false },
 *       { "id": "disk2", "label": "Disque 2", "sps": 9999, "spsDisk": 2 }  // image IPF, par son numéro SPS
 *     ],
 *     "download": { "enabled": true, "url": "https://…", "type": "external",
 *                   "description": "Original Amiga game files",
 *                   "license": "permission",         // "freeware", "commercial", "unknown"
 *                   "sources": "https://github.com/…", // facultatif : sources officielles
 *                   "files": [                       // facultatif : téléchargement direct, si la licence le permet
 *                     { "url": "https://…/disks.zip", "sha256": "…" } ] }
 *   }
 * }
 * }</pre>
 *
 * @param game nom du jeu, affiché à l'utilisateur
 * @param id   identifiant court du portage, utilisé pour le dossier de données
 * @param data ce que le portage attend comme données d'origine
 * @param render3d le jeu dessine en 3D : l'écran « Options » propose la résolution de la 3D
 * @param edition  nom de cette édition du jeu, affiché quand le portage en accepte plusieurs
 *                 (« Disquettes », « CD32 »…) ; par défaut {@code game}
 * @param editions autres éditions acceptées : noms de leurs fichiers de configuration, rangés à
 *                 côté de celui-ci (ressources, assets Android) ; voir {@link PortEditions}
 * @param gpu2d    le jeu sait dessiner sa 2D sur GPU : l'écran « Options » propose le rendu
 *                 (processeur ou carte graphique) et l'éclairage
 */
public record PortConfig(String game, String id, Data data, boolean render3d, String edition, List<String> editions,
        boolean gpu2d) {

    /** Nom de la ressource et du fichier de configuration. */
    public static final String FILE_NAME = "config_adf.json";

    public PortConfig {
        Objects.requireNonNull(game, "game");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(data, "data");
        edition = edition == null || edition.trim().isEmpty() ? game : edition;
        editions = editions == null ? List.of() : List.copyOf(editions);
    }

    public PortConfig(String game, String id, Data data, boolean render3d, String edition, List<String> editions) {
        this(game, id, data, render3d, edition, editions, false);
    }

    public PortConfig(String game, String id, Data data, boolean render3d) {
        this(game, id, data, render3d, null, List.of());
    }

    public PortConfig(String game, String id, Data data) {
        this(game, id, data, false);
    }

    /**
     * Données d'origine attendues.
     *
     * @param required    le jeu ne peut pas démarrer sans elles
     * @param format      {@code "ADF"} (disquettes), {@code "files"} (dossier de fichiers, tiré
     *                    d'archives LHA ou ZIP) ou {@code "none"} (jeu sans données d'origine)
     * @param localImport l'utilisateur peut importer ses propres fichiers
     * @param disks       disquettes attendues ; vide : n'importe quel ADF valide convient
     * @param download    page où se procurer les fichiers, si elle existe
     * @param files       dossier de fichiers attendu, pour le format {@code "files"}
     */
    public record Data(boolean required, String format, boolean localImport, List<DiskSpec> disks,
                       Optional<Download> download, Optional<FilesSpec> files) {

        public Data {
            disks = List.copyOf(disks);
            files = files == null ? Optional.empty() : files;
        }

        public Data(boolean required, String format, boolean localImport, List<DiskSpec> disks,
                    Optional<Download> download) {
            this(required, format, localImport, disks, download, Optional.empty());
        }

        /** Vrai si les données sont un dossier de fichiers plutôt que des disquettes. */
        public boolean usesFiles() {
            return "files".equalsIgnoreCase(format);
        }

        /**
         * Numéros de release SPS exigés quand chaque disquette requise est identifiée par son numéro SPS
         * (seules les images IPF d'origine conviennent), sinon une liste vide.
         */
        public List<Integer> spsReleases() {
            List<DiskSpec> req = disks.stream().filter(d -> !d.optional()).collect(Collectors.toList());
            if (req.isEmpty() || !req.stream().allMatch(d -> !d.sps().isEmpty())) {
                return List.of();
            }
            return req.stream().flatMap(d -> d.sps().stream()).distinct().sorted().collect(Collectors.toList());
        }

        /** Les numéros SPS exigés, écrits sur 4 chiffres et séparés par « / », ou une chaîne vide. */
        public String spsText() {
            return spsReleases().stream().map(n -> String.format(Locale.ROOT, "%04d", n))
                    .collect(Collectors.joining("/"));
        }

        /** Vrai si le portage utilise des disquettes. */
        public boolean usesDisks() {
            return !"none".equalsIgnoreCase(format) && !usesFiles();
        }
    }

    /**
     * Dossier de fichiers d'origine (format {@code "files"}) : par exemple une installation sur
     * disque dur publiée en archives LHA.
     *
     * @param dir      nom du dossier des données ({@code "DemoGame"}) ; vide : la racine
     * @param required fichiers, relatifs à ce dossier, qui doivent tous exister
     * @param extract  débuts de chemins à extraire des archives ({@code "DemoGame/"},
     *                 {@code "Manual/"}…) ; vide : tout
     */
    public record FilesSpec(String dir, List<String> required, List<String> extract) {

        public FilesSpec {
            dir = dir == null ? "" : dir;
            required = List.copyOf(required);
            extract = List.copyOf(extract);
        }
    }

    /**
     * Une disquette attendue. Tous les critères renseignés doivent correspondre ; sans aucun
     * critère, la disquette est attribuée dans l'ordre de découverte.
     *
     * @param id       identifiant (par défaut {@code disk1}, {@code disk2}…)
     * @param label    libellé affiché à l'utilisateur
     * @param sha256   empreintes acceptées (plusieurs versions ou copies du même disque), voir
     *                 {@link fr.eloane.kit.adf.Adf#sha256()}
     * @param volume   nom du volume AmigaDOS
     * @param bootId   début de l'amorce ({@code "DOS"}, {@code "CYT2"}…)
     * @param files    fichiers qui doivent exister sur le volume
     * @param optional le jeu peut démarrer sans elle
     * @param sps      numéros de release SPS acceptés ({@link fr.eloane.kit.adf.IpfImage#release()}) ;
     *                 un ADF, qui n'en a pas, ne remplit jamais ce critère
     * @param spsDisk  numéro de la disquette dans la release
     *                 ({@link fr.eloane.kit.adf.IpfImage#diskNumber()}, 0 pour un jeu à une disquette) ;
     *                 un ADF ne remplit jamais ce critère
     */
    public record DiskSpec(String id, String label, List<String> sha256, Optional<String> volume,
                           Optional<String> bootId, List<String> files, boolean optional,
                           List<Integer> sps, Optional<Integer> spsDisk) {

        public DiskSpec {
            sha256 = Collections.unmodifiableList(sha256.stream().map(h -> h.toLowerCase(Locale.ROOT).trim()).collect(Collectors.toList()));
            files = List.copyOf(files);
            sps = List.copyOf(sps);
        }

        /** Une disquette sans critère SPS. */
        public DiskSpec(String id, String label, List<String> sha256, Optional<String> volume,
                        Optional<String> bootId, List<String> files, boolean optional) {
            this(id, label, sha256, volume, bootId, files, optional, List.of(), Optional.empty());
        }

        /** Vrai si au moins un critère d'identification est renseigné. */
        public boolean hasCriteria() {
            return !sha256.isEmpty() || volume.isPresent() || bootId.isPresent() || !files.isEmpty()
                    || hasSpsCriteria();
        }

        /** Vrai si la disquette est identifiée par son numéro SPS : seule une image IPF peut convenir. */
        public boolean hasSpsCriteria() {
            return !sps.isEmpty() || spsDisk.isPresent();
        }
    }

    /**
     * Où se procurer les fichiers quand ils manquent.
     *
     * @param enabled     proposer le téléchargement à l'utilisateur
     * @param url         page de téléchargement, ouverte dans le navigateur
     * @param type        nature de la source ({@code "external"} : site tiers)
     * @param description texte affiché sous le bouton
     * @param files       fichiers que le lanceur peut télécharger lui-même, avec l'accord de
     *                    l'utilisateur ; vide : seule la page est proposée
     * @param license     droit de diffuser les disquettes : {@code "freeware"} (libérées par les
     *                    ayants droit), {@code "permission"} (accord écrit des ayants droit),
     *                    {@code "commercial"} ou {@code "unknown"} (par défaut)
     * @param sources     sources officielles du jeu, quand les ayants droit les ont publiées (par
     *                    exemple sous GPL, avec les données) : lien affiché sous la description
     */
    public record Download(boolean enabled, URI url, String type, String description, List<DownloadFile> files,
                           String license, Optional<URI> sources) {

        /** Licences qui autorisent le téléchargement direct. */
        public static final List<String> REDISTRIBUTABLE = List.of("freeware", "permission");

        public Download {
            files = List.copyOf(files);
            license = license == null ? "unknown" : license.trim().toLowerCase(Locale.ROOT);
            sources = sources == null ? Optional.empty() : sources;
        }

        public Download(boolean enabled, URI url, String type, String description) {
            this(enabled, url, type, description, List.of(), "unknown", Optional.empty());
        }

        /** Vrai si les ayants droit permettent de diffuser les disquettes. */
        public boolean redistributable() {
            return REDISTRIBUTABLE.contains(license);
        }

        /**
         * Vrai si le lanceur peut télécharger les disquettes lui-même : des fichiers sont déclarés
         * et la licence le permet. Sinon, seule la page est proposée.
         */
        public boolean direct() {
            return enabled && !files.isEmpty() && redistributable();
        }
    }

    /**
     * Un fichier à télécharger : une disquette ({@code .adf}, {@code .adz}) ou une archive
     * {@code .zip} qui en contient. Les disquettes obtenues sont identifiées comme celles importées
     * à la main ; l'empreinte, si elle est donnée, protège contre un fichier modifié sur le serveur.
     *
     * @param url    adresse http(s)
     * @param sha256 empreinte du fichier téléchargé (pas des disquettes qu'il contient)
     */
    public record DownloadFile(URI url, Optional<String> sha256) {

        public DownloadFile {
            sha256 = sha256.map(h -> h.toLowerCase(Locale.ROOT).trim());
        }
    }

    // ------------------------------------------------------------------ lecture

    /** Lit un fichier {@code config_adf.json}. */
    public static PortConfig load(Path file) throws IOException {
        return parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    /** Lit une configuration depuis un flux (ressource, asset Android...). */
    public static PortConfig load(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int r; (r = in.read(buf)) > 0; ) {
            out.write(buf, 0, r);
        }
        return parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
    }

    /**
     * Trouve la configuration du portage : la ressource {@code /config_adf.json} du classpath,
     * sinon le fichier {@code config_adf.json} du dossier courant.
     */
    public static PortConfig locate(ClassLoader loader) throws IOException {
        try (InputStream in = loader.getResourceAsStream(FILE_NAME)) {
            if (in != null) {
                return load(in);
            }
        }
        Path local = Paths.get(FILE_NAME);
        if (Files.isRegularFile(local)) {
            return load(local);
        }
        throw new IOException(FILE_NAME + " introuvable (ni ressource du classpath, ni fichier dans "
                + Paths.get("").toAbsolutePath() + ")");
    }

    /** Analyse le texte JSON. */
    public static PortConfig parse(String json) {
        Map<String, Object> root = map(Json.parse(json), "racine");
        String game = str(root, "game").orElseThrow(() -> new IllegalArgumentException(FILE_NAME + " : \"game\" manquant"));
        String id = str(root, "id").orElse(slug(game));
        Map<String, Object> d = root.containsKey("data") ? map(root.get("data"), "data") : Map.of();

        List<DiskSpec> disks = new ArrayList<>();
        int n = 0;
        for (Object o : list(d.get("disks"), "data.disks")) {
            n++;
            Map<String, Object> m = map(o, "data.disks[" + (n - 1) + "]");
            String diskId = str(m, "id").orElse("disk" + n);
            disks.add(new DiskSpec(diskId, str(m, "label").orElse("Disk " + n),
                    strings(m.get("sha256"), "sha256"), str(m, "volume"), str(m, "bootId"),
                    strings(m.get("files"), "files"), bool(m, "optional", false),
                    integers(m.get("sps"), "sps"),
                    Optional.ofNullable(m.get("spsDisk")).map(v -> integer(v, "spsDisk"))));
        }

        Optional<Download> download = Optional.empty();
        if (d.get("download") != null) {
            Map<String, Object> m = map(d.get("download"), "data.download");
            Optional<String> url = str(m, "url");
            if (url.isPresent()) {
                List<DownloadFile> files = new ArrayList<>();
                int k = 0;
                for (Object o : list(m.get("files"), "data.download.files")) {
                    String where = "data.download.files[" + k++ + "]";
                    Map<String, Object> f = o instanceof String s ? Map.of("url", s) : map(o, where);
                    URI fu = http(str(f, "url").orElseThrow(() -> new IllegalArgumentException(FILE_NAME + " : " + where + ".url manquant")),
                            where + ".url");
                    files.add(new DownloadFile(fu, str(f, "sha256")));
                }
                download = Optional.of(new Download(bool(m, "enabled", true), http(url.get(), "data.download.url"),
                        str(m, "type").orElse("external"), str(m, "description").orElse(""), files,
                        str(m, "license").orElse("unknown"),
                        str(m, "sources").map(u -> http(u, "data.download.sources"))));
            }
        }

        Optional<FilesSpec> files = Optional.empty();
        if (d.get("files") != null) {
            Map<String, Object> m = map(d.get("files"), "data.files");
            files = Optional.of(new FilesSpec(str(m, "dir").orElse(""), strings(m.get("required"), "data.files.required"),
                    strings(m.get("extract"), "data.files.extract")));
        }
        String format = str(d, "format").orElse("ADF");
        if ("files".equalsIgnoreCase(format) && (!files.isPresent() || files.get().required().isEmpty())) {
            throw new IllegalArgumentException(FILE_NAME + " : le format \"files\" demande data.files.required");
        }
        Data data = new Data(bool(d, "required", true), format,
                bool(d, "localImport", true), disks, download, files);
        return new PortConfig(game, id, data, bool(root, "render3d", false), str(root, "edition").orElse(null),
                strings(root.get("editions"), "editions"), bool(root, "gpu2d", false));
    }

    private static URI http(String url, String where) {
        URI uri = URI.create(url.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException(FILE_NAME + " : " + where + " doit être une adresse http(s)");
        }
        return uri;
    }

    /** Identifiant de dossier tiré du nom du jeu : {@code "Demo Game"} → {@code "demo-game"}. */
    public static String slug(String game) {
        String s = Normalizer.normalize(game, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return s.isEmpty() ? "game" : s;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o, String where) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException(FILE_NAME + " : " + where + " doit être un objet");
        }
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o, String where) {
        if (o == null) {
            return Collections.emptyList();
        }
        if (!(o instanceof List)) {
            throw new IllegalArgumentException(FILE_NAME + " : " + where + " doit être un tableau");
        }
        return (List<Object>) o;
    }

    /** Un entier positif ou nul, ou une liste d'entiers. */
    private static List<Integer> integers(Object o, String where) {
        if (o instanceof Long) {
            return List.of(integer(o, where));
        }
        List<Integer> out = new ArrayList<>();
        for (Object v : list(o, where)) {
            out.add(integer(v, where));
        }
        return out;
    }

    private static int integer(Object o, String where) {
        if (!(o instanceof Long) || (Long) o < 0 || (Long) o > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(FILE_NAME + " : " + where + " doit être un entier positif ou nul");
        }
        return ((Long) o).intValue();
    }

    private static List<String> strings(Object o, String where) {
        if (o instanceof String single) {
            return List.of(single);
        }
        List<String> out = new ArrayList<>();
        for (Object e : list(o, where)) {
            out.add(String.valueOf(e));
        }
        return out;
    }

    private static Optional<String> str(Map<String, Object> m, String k) {
        Object o = m.get(k);
        return o == null ? Optional.empty() : Optional.of(String.valueOf(o)).filter(s -> !s.trim().isEmpty());
    }

    private static boolean bool(Map<String, Object> m, String k, boolean dflt) {
        Object o = m.get(k);
        return o instanceof Boolean b ? b : dflt;
    }
}
