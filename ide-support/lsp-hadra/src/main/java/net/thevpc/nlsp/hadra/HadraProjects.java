package net.thevpc.nlsp.hadra;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import net.thevpc.nlsp.api.TextDocument;

/**
 * Maps documents to their inferred HadraLang project state.
 */
final class HadraProjects {

    private static final ConcurrentMap<String, HadraProjectState> STATES = new ConcurrentHashMap<>();

    private HadraProjects() {
    }

    static HadraProjectState stateFor(TextDocument document) {
        Path file = pathOf(document.uri());
        Path rootDir = null;
        String rootId;
        if (file != null) {
            Path parent = file.getParent();
            rootDir = inferRoot(parent);
            rootId = rootDir == null ? String.valueOf(parent) : rootDir.toAbsolutePath().normalize().toString();
        } else {
            rootId = "uri:" + (document.uri() == null ? "" : document.uri());
        }
        final Path finalRoot = rootDir;
        return STATES.computeIfAbsent(rootId, key -> new HadraProjectState(key, finalRoot));
    }

    private static Path inferRoot(Path dir) {
        if (dir == null) {
            return null;
        }
        Path cur = dir;
        for (int i = 0; i < 10 && cur != null; i++) {
            // standard Hadra source-root layout: <project>/src/main/hl
            if (Files.isDirectory(cur.resolve("src").resolve("main").resolve("hl"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        // standalone directory of sibling .hl files (examples, scripts)
        return dir;
    }

    private static Path pathOf(String uri) {
        String path = HadraProjectState.pathOfUri(uri);
        return path == null ? null : Path.of(path);
    }
}
