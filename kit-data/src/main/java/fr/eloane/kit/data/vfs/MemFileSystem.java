package fr.eloane.kit.data.vfs;

import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Le système de fichiers d'un {@link MemoryVolume} : en lecture seule, toujours ouvert. */
final class MemFileSystem extends FileSystem {

    private final MemFileSystemProvider provider;
    private final String name;
    private final MemTree tree = new MemTree();

    MemFileSystem(MemFileSystemProvider provider, String name) {
        this.provider = provider;
        this.name = name;
    }

    String name() {
        return name;
    }

    MemTree tree() {
        return tree;
    }

    @Override
    public FileSystemProvider provider() {
        return provider;
    }

    @Override
    public void close() {
        // rien à libérer : le volume disparaît avec ses chemins
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return true;
    }

    @Override
    public String getSeparator() {
        return "/";
    }

    @Override
    public Iterable<Path> getRootDirectories() {
        return List.of(getPath("/"));
    }

    @Override
    public Iterable<FileStore> getFileStores() {
        return List.of();
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
        return Set.of("basic");
    }

    @Override
    public Path getPath(String first, String... more) {
        return MemPath.parse(this, first, more);
    }

    /** {@code glob:} et {@code regex:}, sans tenir compte de la casse. */
    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
        int colon = syntaxAndPattern.indexOf(':');
        if (colon <= 0) {
            throw new IllegalArgumentException(syntaxAndPattern);
        }
        String syntax = syntaxAndPattern.substring(0, colon);
        String pattern = syntaxAndPattern.substring(colon + 1);
        String regex;
        if (syntax.equalsIgnoreCase("regex")) {
            regex = pattern;
        } else if (syntax.equalsIgnoreCase("glob")) {
            regex = globToRegex(pattern);
        } else {
            throw new UnsupportedOperationException(syntax);
        }
        Pattern p = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        return path -> p.matcher(path.toString()).matches();
    }

    static String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        boolean inGroup = false;
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            switch (c) {
                case '*' -> {
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                        sb.append(".*");
                        i++;
                    } else {
                        sb.append("[^/]*");
                    }
                }
                case '?' -> sb.append("[^/]");
                case '{' -> {
                    sb.append("(?:");
                    inGroup = true;
                }
                case '}' -> {
                    sb.append(')');
                    inGroup = false;
                }
                case ',' -> sb.append(inGroup ? "|" : ",");
                case '[', ']' -> sb.append(c);
                default -> sb.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return sb.toString();
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
        throw new UnsupportedOperationException();
    }

    @Override
    public WatchService newWatchService() {
        throw new UnsupportedOperationException();
    }
}
