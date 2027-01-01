package net.hl.ide.hl4nb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.hl.lsp.HadraFormatSupport;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.WorkspaceSymbolInfo;

/** Workspace symbol search used by NetBeans Go To Symbol / Go To Type. */
public final class HLnbSymbolSearch {

    private HLnbSymbolSearch() {
    }

    /**
     * Searches the symbols of the HadraLang projects at the given roots.
     * Each root contributes one anchor document; the compiler-backed model
     * discovers the rest of that module/project from it.
     */
    public static List<WorkspaceSymbolInfo> search(String query, List<Path> projectRoots) {
        if (projectRoots == null || projectRoots.isEmpty()) {
            return List.of();
        }
        List<TextDocument> anchors = new ArrayList<>();
        for (Path root : projectRoots) {
            TextDocument anchor = anchorFor(root);
            if (anchor != null) {
                anchors.add(anchor);
            }
        }
        if (anchors.isEmpty()) {
            return List.of();
        }
        try {
            return new HadraFormatSupport().workspaceSymbols(query, anchors);
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static TextDocument anchorFor(Path root) {
        if (root == null) {
            return null;
        }
        Path base = Files.isDirectory(root.resolve("src").resolve("main").resolve("hl"))
                ? root.resolve("src").resolve("main").resolve("hl") : root;
        try (Stream<Path> stream = Files.walk(base, 8)) {
            List<Path> candidates = new ArrayList<>();
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".hl"))
                    .filter(p -> !"module.hl".equalsIgnoreCase(p.getFileName().toString()))
                    .filter(p -> !isIgnored(p))
                    .limit(40)
                    .forEach(candidates::add);
            candidates.sort((a, b) -> a.toString().compareTo(b.toString()));
            for (Path file : candidates) {
                try {
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    return TextDocument.of(file.toUri().toString(), "hl", text);
                } catch (IOException ignored) {
                    // try the next candidate
                }
            }
        } catch (IOException ignored) {
            // unreadable root
        }
        return null;
    }

    private static boolean isIgnored(Path path) {
        for (Path part : path) {
            String name = part.toString();
            if ("target".equals(name) || "build".equals(name) || "out".equals(name)
                    || ".git".equals(name) || ".idea".equals(name)) {
                return true;
            }
        }
        return false;
    }
}
