package fr.eloane.kit.data;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Télécharge les fichiers de {@code data.download.files} puis les importe comme des fichiers
 * choisis par l'utilisateur ({@link DiskImporter}) : les disquettes obtenues sont ensuite
 * identifiées par la recherche habituelle. N'est appelé que sur demande explicite de
 * l'utilisateur.
 *
 * <p>Fonctionne sur desktop et sur Android (l'application doit alors déclarer la permission
 * {@code android.permission.INTERNET}).
 */
public final class DiskDownloader {

    /** Aucun fichier de disquettes ne dépasse cette taille. */
    public static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final Pattern FILENAME = Pattern.compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE);

    private final Path storage;
    private final String userAgent;
    /** Configuration du portage (format des données) ; null : disquettes. */
    private final PortConfig config;

    /**
     * @param storage   dossier de stockage des disquettes ({@link DataDirs#storage()})
     * @param userAgent identification envoyée aux serveurs, par exemple {@code "demo-java"}
     */
    public DiskDownloader(Path storage, String userAgent) {
        this(storage, userAgent, null);
    }

    /** Téléchargement selon le format du portage (archives décompressées pour le format {@code "files"}). */
    public DiskDownloader(Path storage, String userAgent, PortConfig config) {
        this.storage = storage;
        this.userAgent = userAgent;
        this.config = config;
    }

    /**
     * Télécharge et importe tous les fichiers. Ne lève pas d'exception : un fichier en échec est
     * signalé dans {@link DiskImporter.Result#problems()} et les suivants sont quand même tentés.
     *
     * @param progress reçoit l'avancement global et le nom du fichier en cours
     */
    public DiskImporter.Result download(List<PortConfig.DownloadFile> files, Progress progress) {
        List<Path> written = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int skipped = 0;
        DiskImporter importer = config != null ? new DiskImporter(storage, config) : new DiskImporter(storage);
        boolean gameFiles = config != null && config.data().usesFiles();
        java.util.Set<String> done = gameFiles ? GameFiles.extracted(storage) : java.util.Set.of();
        int n = files.size();
        for (int i = 0; i < n; i++) {
            PortConfig.DownloadFile f = files.get(i);
            int index = i;
            String label = f.url().getHost();
            String last = base(f.url().getPath() == null ? "" : f.url().getPath());
            if (gameFiles && done.contains(last)) {
                skipped++;                                 // archive déjà décompressée : reprise
                continue;
            }
            Path tmp = null;
            try {
                Files.createDirectories(storage);
                tmp = Files.createTempFile(storage, ".download-", ".tmp");
                String name = fetch(f.url(), tmp, (frac, nm) -> progress.update((index + frac) / n, nm));
                if (f.sha256().isPresent()) {
                    String sha = sha256(tmp);
                    if (!sha.equals(f.sha256().get())) {
                        throw new IOException("fichier différent de celui attendu (sha256 " + sha + ")");
                    }
                }
                try (InputStream in = Files.newInputStream(tmp)) {
                    DiskImporter.Result r = importer.importStream(name, in);
                    written.addAll(r.written());
                    skipped += r.skipped();
                    problems.addAll(r.problems());
                }
            } catch (IOException | RuntimeException e) {
                String why = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                problems.add(label + " : " + why);
            } finally {
                if (tmp != null) {
                    try {
                        Files.deleteIfExists(tmp);
                    } catch (IOException e) {
                        // fichier temporaire : sans importance
                    }
                }
            }
        }
        progress.update(1, "");
        return new DiskImporter.Result(written, skipped, problems);
    }

    /** Télécharge {@code url} dans {@code target} et renvoie le nom du fichier distant. */
    private String fetch(URI url, Path target, Progress progress) throws IOException {
        URI current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            checkScheme(current);
            HttpURLConnection c = (HttpURLConnection) current.toURL().openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(CONNECT_TIMEOUT_MS);
                c.setReadTimeout(READ_TIMEOUT_MS);
                c.setRequestProperty("User-Agent", userAgent);
                c.setRequestProperty("Accept", "*/*");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = c.getHeaderField("Location");
                    if (location == null) {
                        throw new IOException("redirection HTTP " + code + " sans adresse");
                    }
                    current = current.resolve(location.trim());
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IOException("réponse HTTP " + code + " de " + current.getHost());
                }
                long length = c.getContentLengthLong();
                if (length > MAX_BYTES) {
                    throw new IOException("fichier trop volumineux (" + length + " octets)");
                }
                String name = fileName(c.getHeaderField("Content-Disposition"), current);
                progress.update(0, name);
                try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    long total = 0;
                    for (int r; (r = in.read(buf)) > 0; ) {
                        total += r;
                        if (total > MAX_BYTES) {
                            throw new IOException("fichier trop volumineux (plus de " + MAX_BYTES + " octets)");
                        }
                        out.write(buf, 0, r);
                        if (length > 0) {
                            progress.update(Math.min(1, (double) total / length), name);
                        }
                    }
                    if (length > 0 && total < length) {
                        throw new IOException("téléchargement interrompu (" + total + " octets sur " + length + ")");
                    }
                }
                return name;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("trop de redirections depuis " + url.getHost());
    }

    private static void checkScheme(URI u) throws IOException {
        String s = u.getScheme();
        if (!"https".equalsIgnoreCase(s) && !"http".equalsIgnoreCase(s)) {
            throw new IOException("adresse refusée : " + u);
        }
    }

    /** Nom du fichier : en-tête Content-Disposition, sinon dernier segment de l'adresse. */
    static String fileName(String disposition, URI url) {
        if (disposition != null) {
            Matcher m = FILENAME.matcher(disposition);
            String best = null;
            while (m.find()) {
                best = m.group(1).trim();
            }
            if (best != null && !best.isEmpty()) {
                try {
                    best = URLDecoder.decode(best.replace("+", "%2B"), StandardCharsets.UTF_8.name());
                } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
                    // nom laissé tel quel
                }
                return base(best);
            }
        }
        String path = url.getPath() == null ? "" : url.getPath();
        String last = base(path);
        return last.isEmpty() || !last.contains(".") ? url.getHost() + ".bin" : last;
    }

    private static String base(String s) {
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        return s.substring(slash + 1).trim();
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                for (int r; (r = in.read(buf)) > 0; ) {
                    md.update(buf, 0, r);
                }
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte b : md.digest()) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString().toLowerCase(Locale.ROOT);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
