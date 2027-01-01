package net.hl.ide.hl4nb;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectInformation;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.spi.jumpto.symbol.SymbolDescriptor;
import org.netbeans.spi.jumpto.symbol.SymbolProvider;
import org.netbeans.spi.jumpto.type.SearchType;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ImageUtilities;
import org.openide.util.lookup.ServiceProvider;

/** Fallback Go To Symbol provider when no HadraLang editor has started the LSP server yet. */
@ServiceProvider(service = SymbolProvider.class, position = 60)
public final class HLnbSymbolProvider implements SymbolProvider {

    private static final Icon ICON = ImageUtilities.loadImageIcon("net/hl/ide/hl4nb/hl-16.png", false);

    @Override
    public String name() {
        return "hadra";
    }

    @Override
    public String getDisplayName() {
        return "HadraLang Symbols";
    }

    @Override
    public void computeSymbolNames(Context context, Result result) {
        if (context == null || result == null || HLnbDocuments.hasOpenHadraDocument()) {
            return;
        }
        String query = context.getText() == null ? "" : context.getText().trim();
        String search = searchText(query, context.getSearchType());
        for (WorkspaceSymbolInfo info : HLnbSymbolSearch.search(search, projectRoots())) {
            result.addResult(new DescriptorImpl(info));
        }
    }

    @Override
    public void cancel() {
    }

    @Override
    public void cleanup() {
    }

    private static String searchText(String query, SearchType type) {
        if (type == SearchType.REGEXP || type == SearchType.CASE_INSENSITIVE_REGEXP) {
            return query.replaceAll("[^A-Za-z0-9_$]", "");
        }
        return query;
    }

    static List<Path> projectRoots() {
        List<Path> roots = new ArrayList<>();
        try {
            for (Project project : OpenProjects.getDefault().getOpenProjects()) {
                if (project == null) {
                    continue;
                }
                File dir = FileUtil.toFile(project.getProjectDirectory());
                if (dir != null && hasHadraSources(dir.toPath())) {
                    roots.add(dir.toPath());
                }
            }
        } catch (Throwable ignored) {
            // no open projects / platform unavailable
        }
        return roots;
    }

    private static boolean hasHadraSources(Path root) {
        Path src = root.resolve("src").resolve("main").resolve("hl");
        if (java.nio.file.Files.isDirectory(src)) {
            return true;
        }
        try (java.util.stream.Stream<Path> stream = java.nio.file.Files.walk(root, 5)) {
            return stream.filter(java.nio.file.Files::isRegularFile)
                    .anyMatch(p -> p.getFileName().toString().toLowerCase().endsWith(".hl"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static final class DescriptorImpl extends SymbolDescriptor {
        private final WorkspaceSymbolInfo info;

        DescriptorImpl(WorkspaceSymbolInfo info) {
            this.info = info;
        }

        @Override
        public Icon getIcon() {
            return ICON;
        }

        @Override
        public String getSymbolName() {
            return info.name();
        }

        @Override
        public String getOwnerName() {
            if (info.containerName() != null && !info.containerName().isBlank()) {
                return info.containerName();
            }
            FileObject file = getFileObject();
            return file == null ? "" : file.getNameExt();
        }

        @Override
        public String getProjectName() {
            ProjectInformation pi = projectInformation();
            return pi == null ? null : pi.getDisplayName();
        }

        @Override
        public Icon getProjectIcon() {
            ProjectInformation pi = projectInformation();
            return pi == null ? null : pi.getIcon();
        }

        @Override
        public FileObject getFileObject() {
            return HLnbDocuments.fileObjectForUri(info.location().uri());
        }

        @Override
        public int getOffset() {
            FileObject file = getFileObject();
            if (file == null) {
                return -1;
            }
            try {
                net.hl.lsp.api.TextDocument doc = HLnbDocuments.snapshot(file);
                return HLnbDocuments.offsets(doc, info.location().range())[0];
            } catch (Throwable ignored) {
                return -1;
            }
        }

        @Override
        public void open() {
            HLnbDocuments.openLocation(info.location());
        }

        @Override
        public String getSimpleName() {
            return info.name();
        }

        private ProjectInformation projectInformation() {
            FileObject file = getFileObject();
            if (file == null) {
                return null;
            }
            Project project = FileOwnerQuery.getOwner(file);
            return project == null ? null : ProjectUtils.getInformation(project);
        }
    }
}
