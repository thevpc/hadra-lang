package net.hl.ide.hl4nb.project;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;
import java.util.logging.Level;
import java.util.logging.Logger;

import net.hl.compiler.ast.HNBlock;
import net.hl.compiler.core.HadraContext;
import net.hl.compiler.index.HIndexedClass;
import net.hl.compiler.index.HIndexerImpl;
import net.thevpc.jeep.core.JIndexQuery;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.hl.ide.hl4nb.editor.parser.HLnbParser;
import net.hl.ide.hl4nb.editor.parser.HLnbSilentCompilerLog;
import net.hl.ide.hl4nb.editor.semantic.LHnbProjectContext;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JCompilationUnit;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.source.JTextSourceFactory;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.SourceGroup;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Per-project (or per-standalone-document) completion index.
 *
 * Preparing the SDK and indexing changed source files is done once and cached.
 * All index mutations and completion queries are serialized on {@link #lock()}
 * because {@code HIndexerImpl} lazily mutates its store while answering queries.
 */
public final class HLnbProjectState {

    private static final Logger LOG = Logger.getLogger(HLnbProjectState.class.getName());

    private final String rootId;
    private final HLnbJIndexStore store;
    private final HIndexerImpl indexer;
    private final LHnbProjectContext context;
    private final Object lock = new Object();
    private final Map<String, FileStamp> indexedProjectFiles = new HashMap<>();
    private boolean sdkAttempted;
    private boolean sdkAvailable;
    private volatile List<HIndexedClass> commonTypeCache;

    public HLnbProjectState(String rootId) {
        this.rootId = rootId;
        this.store = new HLnbJIndexStore(rootId);
        this.indexer = new HIndexerImpl(store);
        this.context = new LHnbProjectContext(HadraLanguageSingleton.HADRA_LANGUAGE, indexer, rootId);
    }

    public String rootId() {
        return rootId;
    }

    public HLnbJIndexStore store() {
        return store;
    }

    public HIndexerImpl indexer() {
        return indexer;
    }

    public LHnbProjectContext projectContext() {
        ensureSdk();
        return context;
    }

    public Object lock() {
        return lock;
    }

    public boolean isSdkAvailable() {
        ensureSdk();
        return sdkAvailable;
    }

    public void ensureSdk() {
        synchronized (lock) {
            if (sdkAttempted) {
                return;
            }
            sdkAttempted = true;
            try {
                int packages = indexer.indexSDK(null, false, null);
                sdkAvailable = packages > 0;
            } catch (Throwable ex) {
                // Keep the editor usable even if platform indexing is unavailable.
                LOG.log(Level.WARNING, "Unable to index the running JDK for HadraLang completion", ex);
                sdkAvailable = false;
            }
        }
    }

    /**
     * Commonly used JDK types, decoded lazily once per context. Kept separate
     * from project source types because those change frequently.
     */
    public List<HIndexedClass> commonTypes() {
        ensureSdk();
        List<HIndexedClass> cached = commonTypeCache;
        if (cached != null) {
            return cached;
        }
        synchronized (lock) {
            if (commonTypeCache != null) {
                return commonTypeCache;
            }
            Map<String, HIndexedClass> merged = new java.util.LinkedHashMap<>();
            if (sdkAvailable) {
                for (String pkg : new String[]{"java.lang", "java.util", "java.io", "java.math"}) {
                    try {
                        for (HIndexedClass type : indexer.searchTypes(
                                new JIndexQuery().whereEq("packages", pkg))) {
                            if (type != null && type.getFullName() != null) {
                                merged.put(type.getFullName(), type);
                            }
                        }
                    } catch (Throwable ex) {
                        LOG.log(Level.FINE, "Unable to decode JDK package " + pkg, ex);
                    }
                }
            }
            commonTypeCache = Collections.unmodifiableList(new ArrayList<>(merged.values()));
            return commonTypeCache;
        }
    }

    /**
     * Indexes all {@code *.hl} files under the project's HadraLang source roots.
     * Unchanged files are skipped using a (lastModified, size) stamp.
     */
    public void indexProjectSources(Project project) {
        if (project == null) {
            return;
        }
        ensureSdk();
        synchronized (lock) {
            List<FileObject> files = new ArrayList<>();
            collectHadraFiles(project, files);
            Set<String> present = new HashSet<>();
            for (FileObject file : files) {
                String path = file.getPath();
                present.add(path);
                java.util.Date modifiedDate = file.lastModified();
                long lastModified = modifiedDate == null ? 0L : modifiedDate.getTime();
                long size = file.getSize();
                FileStamp previous = indexedProjectFiles.get(path);
                if (previous != null && previous.lastModified == lastModified && previous.size == size) {
                    continue;
                }
                String text;
                try {
                    text = readText(file);
                } catch (Throwable ex) {
                    LOG.log(Level.FINE, "Unable to read Hadra file " + path, ex);
                    continue;
                }
                java.io.File physical = FileUtil.toFile(file);
                java.nio.file.Path physicalPath = physical == null ? null : physical.toPath();
                if (indexText(path, text, physicalPath)) {
                    indexedProjectFiles.put(path, new FileStamp(lastModified, size));
                }
            }
            List<String> removed = new ArrayList<>();
            for (String path : indexedProjectFiles.keySet()) {
                if (!present.contains(path)) {
                    removed.add(path);
                }
            }
            for (String path : removed) {
                indexedProjectFiles.remove(path);
                try {
                    store.removeIndex(path);
                } catch (Throwable ignored) {
                    // stale index entries are harmless
                }
            }
        }
    }

    /**
     * Refreshes the currently edited compilation unit in the index.
     */
    public void indexCurrentSource(JCompilationUnit compilationUnit) {
        if (compilationUnit == null) {
            return;
        }
        ensureSdk();
        synchronized (lock) {
            try {
                if (compilationUnit.getAst() instanceof HNBlock) {
                    indexer.indexSource(compilationUnit, null);
                }
            } catch (Throwable ex) {
                LOG.log(Level.FINE, "Unable to index current Hadra source", ex);
            }
        }
    }

    private boolean indexText(String path, String text, java.nio.file.Path physicalPath) {
        try {
            HLnbParser.PreparedSource prepared = HLnbParser.prepareSource(text, physicalPath);
            JContext context = HadraLanguageSingleton.HADRA_LANGUAGE.newContext();
            context.log(new HLnbSilentCompilerLog());
            JCompilationUnit unit = new DefaultJCompilationUnit(
                    JTextSourceFactory.fromString(prepared.compiledText, path), context);
            if (unit.getAst() instanceof HNBlock) {
                indexer.indexSource(unit, null);
                return true;
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to index Hadra source " + path, ex);
        }
        return false;
    }

    private static void collectHadraFiles(Project project, List<FileObject> out) {
        try {
            for (SourceGroup group : ProjectUtils.getSources(project)
                    .getSourceGroups(HLSourcesImpl.TYPE_HADRA)) {
                collect(group.getRootFolder(), out);
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to enumerate HadraLang source roots", ex);
        }
    }

    private static void collect(FileObject folder, List<FileObject> out) {
        if (folder == null || !folder.isFolder() || !folder.isValid()) {
            return;
        }
        for (FileObject child : folder.getChildren()) {
            if (!child.isValid()) {
                continue;
            }
            if (child.isFolder()) {
                collect(child, out);
            } else if ("hl".equalsIgnoreCase(child.getExt())) {
                out.add(child);
            }
        }
    }

    private static String readText(FileObject file) throws IOException {
        java.io.File physical = FileUtil.toFile(file);
        if (physical != null) {
            Path path = physical.toPath();
            try {
                return Files.readString(path, StandardCharsets.UTF_8);
            } catch (java.nio.charset.MalformedInputException ex) {
                return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            }
        }
        try (InputStream in = file.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static final class FileStamp {
        final long lastModified;
        final long size;

        FileStamp(long lastModified, long size) {
            this.lastModified = lastModified;
            this.size = size;
        }
    }
}
