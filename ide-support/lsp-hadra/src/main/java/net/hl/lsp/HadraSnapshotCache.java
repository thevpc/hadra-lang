package net.hl.lsp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.hl.compiler.lsp.HLSPCompiler;

/**
 * Small bounded LRU cache of compiler snapshots keyed by the full project
 * source content (root id + every source name/text). Repeated IDE requests on
 * unchanged sources (diagnostics, symbols, hover, semantic tokens, completion,
 * references, rename) reuse the parsed/resolved compiler model instead of
 * compiling the project again. Any text change changes the key immediately.
 */
final class HadraSnapshotCache {

    private static final int MAX_ENTRIES = 4;
    private static final long MAX_TOTAL_CHARS = 8L * 1024L * 1024L;

    private static final Map<String, HLSPCompiler.Snapshot> CACHE =
            new LinkedHashMap<>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, HLSPCompiler.Snapshot> eldest) {
                    return size() > MAX_ENTRIES;
                }
            };

    private HadraSnapshotCache() {
    }

    static HLSPCompiler.Snapshot getOrCompile(String rootId, List<HLSPCompiler.Source> sources) {
        return getOrCompile(rootId, sources, false);
    }

    static HLSPCompiler.Snapshot getOrCompile(String rootId, List<HLSPCompiler.Source> sources,
                                              boolean forceV1) {
        long chars = 0;
        for (HLSPCompiler.Source source : sources) {
            chars += source.text == null ? 0 : source.text.length();
        }
        if (chars > MAX_TOTAL_CHARS) {
            return compile(sources, rootId, forceV1);
        }
        String key = key(rootId, sources, forceV1);
        if (key == null) {
            return compile(sources, rootId, forceV1);
        }
        synchronized (CACHE) {
            HLSPCompiler.Snapshot cached = CACHE.get(key);
            if (cached != null) {
                return cached;
            }
        }
        HLSPCompiler.Snapshot compiled = compile(sources, rootId, forceV1);
        synchronized (CACHE) {
            CACHE.put(key, compiled);
        }
        return compiled;
    }

    private static HLSPCompiler.Snapshot compile(List<HLSPCompiler.Source> sources,
                                                 String rootId, boolean forceV1) {
        return HLSPCompiler.compile(HadraLanguageHolder.get(), sources, rootId, forceV1);
    }

    private static String key(String rootId, List<HLSPCompiler.Source> sources, boolean forceV1) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, rootId);
            digest.update((byte) (forceV1 ? 1 : 0));
            for (HLSPCompiler.Source source : sources) {
                update(digest, source.name);
                update(digest, source.text);
            }
            byte[] hash = digest.digest();
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    private static void update(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(new byte[]{0, 0, 0, 0});
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }
}
