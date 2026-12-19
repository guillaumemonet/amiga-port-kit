package fr.eloane.kit.data.vfs;

import java.io.File;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.ProviderMismatchException;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Chemin d'un volume en mémoire : « / » comme séparateur (« \ » accepté), casse ignorée. */
final class MemPath implements Path {

    private final MemFileSystem fs;
    private final boolean absolute;
    private final List<String> names;

    MemPath(MemFileSystem fs, boolean absolute, List<String> names) {
        this.fs = fs;
        this.absolute = absolute;
        this.names = Collections.unmodifiableList(new ArrayList<>(names));
    }

    static MemPath parse(MemFileSystem fs, String first, String... more) {
        StringBuilder sb = new StringBuilder(first);
        for (String m : more) {
            if (!m.isEmpty()) {
                sb.append('/').append(m);
            }
        }
        String s = sb.toString().replace('\\', '/');
        return new MemPath(fs, s.startsWith("/"), split(s));
    }

    /** Les noms d'un chemin, sans les séparateurs vides. */
    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String n : s.replace('\\', '/').split("/")) {
            if (!n.isEmpty()) {
                out.add(n);
            }
        }
        return out;
    }

    List<String> names() {
        return names;
    }

    /** Noms du chemin absolu normalisé. */
    List<String> resolvedNames() {
        return ((MemPath) toAbsolutePath().normalize()).names;
    }

    MemFileSystem fs() {
        return fs;
    }

    private MemPath check(Path other) {
        if (!(other instanceof MemPath) || ((MemPath) other).fs != fs) {
            throw new ProviderMismatchException();
        }
        return (MemPath) other;
    }

    @Override
    public FileSystem getFileSystem() {
        return fs;
    }

    @Override
    public boolean isAbsolute() {
        return absolute;
    }

    @Override
    public Path getRoot() {
        return absolute ? new MemPath(fs, true, List.of()) : null;
    }

    @Override
    public Path getFileName() {
        return names.isEmpty() ? null : new MemPath(fs, false, List.of(names.get(names.size() - 1)));
    }

    @Override
    public Path getParent() {
        if (names.isEmpty() || names.size() == 1 && !absolute) {
            return null;
        }
        return new MemPath(fs, absolute, names.subList(0, names.size() - 1));
    }

    @Override
    public int getNameCount() {
        return names.size();
    }

    @Override
    public Path getName(int index) {
        return new MemPath(fs, false, List.of(names.get(index)));
    }

    @Override
    public Path subpath(int beginIndex, int endIndex) {
        return new MemPath(fs, false, names.subList(beginIndex, endIndex));
    }

    @Override
    public boolean startsWith(Path other) {
        if (!(other instanceof MemPath) || ((MemPath) other).fs != fs) {
            return false;
        }
        MemPath o = (MemPath) other;
        if (o.absolute != absolute || o.names.size() > names.size()) {
            return false;
        }
        for (int i = 0; i < o.names.size(); i++) {
            if (!o.names.get(i).equalsIgnoreCase(names.get(i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean startsWith(String other) {
        return startsWith(parse(fs, other));
    }

    @Override
    public boolean endsWith(Path other) {
        if (!(other instanceof MemPath) || ((MemPath) other).fs != fs) {
            return false;
        }
        MemPath o = (MemPath) other;
        if (o.absolute) {
            return equals(o);
        }
        int off = names.size() - o.names.size();
        if (off < 0) {
            return false;
        }
        for (int i = 0; i < o.names.size(); i++) {
            if (!o.names.get(i).equalsIgnoreCase(names.get(off + i))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean endsWith(String other) {
        return endsWith(parse(fs, other));
    }

    @Override
    public Path normalize() {
        List<String> out = new ArrayList<>();
        for (String n : names) {
            if (n.equals(".")) {
                continue;
            }
            if (n.equals("..") && !out.isEmpty() && !out.get(out.size() - 1).equals("..")) {
                out.remove(out.size() - 1);
            } else if (!(n.equals("..") && absolute)) {
                out.add(n);
            }
        }
        return new MemPath(fs, absolute, out);
    }

    @Override
    public Path resolve(Path other) {
        MemPath o = check(other);
        if (o.absolute) {
            return o;
        }
        List<String> all = new ArrayList<>(names);
        all.addAll(o.names);
        return new MemPath(fs, absolute, all);
    }

    @Override
    public Path resolve(String other) {
        return resolve(parse(fs, other));
    }

    @Override
    public Path resolveSibling(Path other) {
        Path parent = getParent();
        return parent == null ? other : parent.resolve(other);
    }

    @Override
    public Path resolveSibling(String other) {
        return resolveSibling(parse(fs, other));
    }

    @Override
    public Path relativize(Path other) {
        MemPath o = check(other);
        if (o.absolute != absolute) {
            throw new IllegalArgumentException("chemins de natures différentes");
        }
        int common = 0;
        while (common < names.size() && common < o.names.size()
                && names.get(common).equalsIgnoreCase(o.names.get(common))) {
            common++;
        }
        List<String> out = new ArrayList<>();
        for (int i = common; i < names.size(); i++) {
            out.add("..");
        }
        out.addAll(o.names.subList(common, o.names.size()));
        return new MemPath(fs, false, out);
    }

    @Override
    public URI toUri() {
        try {
            return new URI(MemFileSystemProvider.SCHEME, null, "/" + fs.name() + toAbsolutePath(), null);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Path toAbsolutePath() {
        return absolute ? this : new MemPath(fs, true, names);
    }

    @Override
    public Path toRealPath(LinkOption... options) throws java.io.IOException {
        MemPath p = (MemPath) toAbsolutePath().normalize();
        MemTree.Node n = fs.tree().find(p.names);
        if (n == null) {
            throw new NoSuchFileException(toString());
        }
        // l'orthographe réelle de chaque nom
        List<String> real = new ArrayList<>();
        MemTree.Node at = fs.tree().root;
        for (String s : p.names) {
            at = at.children.get(MemoryVolume.key(s));
            real.add(at.name);
        }
        return new MemPath(fs, true, real);
    }

    @Override
    public File toFile() {
        throw new UnsupportedOperationException("fichier en mémoire (volume " + fs.name()
                + ") : lire avec Files.newByteChannel ou Files.readAllBytes");
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
        throw new UnsupportedOperationException();
    }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>... events) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Iterator<Path> iterator() {
        List<Path> out = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            out.add(getName(i));
        }
        return out.iterator();
    }

    @Override
    public int compareTo(Path other) {
        return key().compareTo(((MemPath) other).key());
    }

    private String key() {
        return toString().toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof MemPath && ((MemPath) o).fs == fs && ((MemPath) o).key().equals(key());
    }

    @Override
    public int hashCode() {
        return key().hashCode();
    }

    @Override
    public String toString() {
        String s = String.join("/", names);
        return absolute ? "/" + s : s;
    }
}
