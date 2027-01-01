package net.hl.lsp;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

import net.hl.lsp.api.TextDocument;

/**
 * Per-project source cache. The actual language model is produced by the
 * Hadra compiler ({@link net.hl.compiler.lsp.HLSPCompiler}); this cache only
 * keeps the current project source texts available to the compiler.
 */
public final class HadraProjectState {

    public static final class ProjectFile {
        public final String uri;
        public final TextDocument document;

        ProjectFile(String uri, TextDocument document) {
            this.uri = uri;
            this.document = document;
        }
    }

    /** Live text of the documents open in the editor; takes precedence over the file on disk. */
    private static final Map<String, TextDocument> OPEN = new java.util.concurrent.ConcurrentHashMap<>();

    public static void documentOpened(TextDocument document) {
        if (document != null && document.uri() != null) {
            OPEN.put(document.uri(), document);
        }
    }

    public static void documentClosed(String uri) {
        if (uri != null) {
            OPEN.remove(uri);
        }
    }

    /** Replaces the live document set (used by IDE integrations that do not go through LSP didOpen/didChange). */
    public static void setOpenDocuments(java.util.Collection<TextDocument> documents) {
        OPEN.clear();
        if (documents != null) {
            for (TextDocument document : documents) {
                documentOpened(document);
            }
        }
    }

    public static java.util.List<TextDocument> openDocuments() {
        return new ArrayList<>(OPEN.values());
    }

    private static final Logger LOG = Logger.getLogger(HadraProjectState.class.getName());
    private static final int MAX_FILES = 200;
    private static final long MAX_FILE_SIZE = 2L * 1024L * 1024L;

    private final String rootId;
    private final Path rootDir;
    private final Object lock = new Object();
    private final Map<String, CachedFile> fileCache = new LinkedHashMap<>();

    private static final class CachedFile {
        final long lastModified;
        final long size;
        final ProjectFile file;

        CachedFile(long lastModified, long size, ProjectFile file) {
            this.lastModified = lastModified;
            this.size = size;
            this.file = file;
        }
    }

    public HadraProjectState(String rootId, Path rootDir) {
        this.rootId = rootId;
        this.rootDir = rootDir;
    }

    public String rootId() {
        return rootId;
    }

    public Path rootDir() {
        return rootDir;
    }

    public Object lock() {
        return lock;
    }

    /**
     * A module/source root with a sibling {@code module.hl} descriptor is a
     * Standard Dialect v1 module: each source file inherits v1 from the module
     * header even though it has no {@code def module} block itself.
     */
    public boolean v1Module() {
        return rootDir != null && Files.isRegularFile(rootDir.resolve("module.hl"));
    }

    /**
     * Returns sibling project files for the current document. The current
     * document itself is excluded; callers pass its live text to the compiler.
     */
    public List<ProjectFile> projectFiles(TextDocument current) {
        if (rootDir == null || !Files.isDirectory(rootDir)) {
            return Collections.emptyList();
        }
        synchronized (lock) {
            Path base = rootDir;
            Path sourceRoot = rootDir.resolve("src").resolve("main").resolve("hl");
            if (Files.isDirectory(sourceRoot)) {
                base = sourceRoot;
            }
            Set<Path> paths = new TreeSet<>();
            try (Stream<Path> stream = Files.walk(base, 6)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".hl"))
                        .filter(p -> !isIgnored(p))
                        .limit(MAX_FILES * 4L)
                        .forEach(paths::add);
            } catch (IOException ex) {
                LOG.log(Level.FINE, "Unable to scan HadraLang project files under " + base, ex);
            }
            String currentPath = pathOfUri(current.uri());
            Set<String> present = new TreeSet<>();
            List<ProjectFile> result = new ArrayList<>();
            for (Path path : paths) {
                if (result.size() >= MAX_FILES) {
                    break;
                }
                String key = path.toAbsolutePath().normalize().toString();
                if (currentPath != null && currentPath.equals(key)) {
                    continue;
                }
                present.add(key);
                long lastModified;
                long size;
                try {
                    lastModified = Files.getLastModifiedTime(path).toMillis();
                    size = Files.size(path);
                } catch (IOException ex) {
                    continue;
                }
                if (size > MAX_FILE_SIZE) {
                    continue;
                }
                CachedFile cached = fileCache.get(key);
                if (cached == null || cached.lastModified != lastModified || cached.size != size) {
                    try {
                        String text = Files.readString(path, StandardCharsets.UTF_8);
                        String uri = path.toUri().toString();
                        TextDocument document = new TextDocument(uri, "hl", 0, text);
                        cached = new CachedFile(lastModified, size, new ProjectFile(uri, document));
                        fileCache.put(key, cached);
                    } catch (Throwable ex) {
                        LOG.log(Level.FINE, "Unable to read Hadra file " + path, ex);
                        continue;
                    }
                }
                TextDocument open = OPEN.get(cached.file.uri);
                result.add(open == null ? cached.file : new ProjectFile(cached.file.uri, open));
            }
            fileCache.keySet().removeIf(key -> !present.contains(key) && !key.equals(currentPath));
            return result;
        }
    }

    private static boolean isIgnored(Path path) {
        for (Path part : path) {
            String name = part.toString();
            if ("target".equals(name) || ".git".equals(name) || ".idea".equals(name)
                    || "build".equals(name) || "out".equals(name)) {
                return true;
            }
        }
        return false;
    }

    public static String pathOfUri(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        try {
            URI parsed = URI.create(uri);
            if (parsed.getScheme() == null || "file".equalsIgnoreCase(parsed.getScheme())) {
                Path path = parsed.getScheme() == null ? Path.of(uri) : Path.of(parsed);
                return path.toAbsolutePath().normalize().toString();
            }
        } catch (Throwable ignored) {
            // non-file URI
        }
        return null;
    }
}
