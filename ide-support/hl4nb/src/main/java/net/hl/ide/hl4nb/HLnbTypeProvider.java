package net.hl.ide.hl4nb;

import java.util.List;
import javax.swing.Icon;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import org.netbeans.spi.jumpto.type.SearchType;
import org.netbeans.spi.jumpto.type.TypeDescriptor;
import org.netbeans.spi.jumpto.type.TypeProvider;
import org.openide.filesystems.FileObject;
import org.openide.util.lookup.ServiceProvider;

/** Fallback Go To Type provider for HadraLang before an LSP session is started. */
@ServiceProvider(service = TypeProvider.class, position = 60)
public final class HLnbTypeProvider implements TypeProvider {

    private static final javax.swing.Icon ICON =
            org.openide.util.ImageUtilities.loadImageIcon("net/hl/ide/hl4nb/hl-16.png", false);

    @Override
    public String name() {
        return "hadra";
    }

    @Override
    public String getDisplayName() {
        return "HadraLang Types";
    }

    @Override
    public void computeTypeNames(Context context, Result result) {
        if (context == null || result == null || HLnbDocuments.hasOpenHadraDocument()) {
            return;
        }
        String query = context.getText() == null ? "" : context.getText().trim();
        if (context.getSearchType() == SearchType.REGEXP
                || context.getSearchType() == SearchType.CASE_INSENSITIVE_REGEXP) {
            query = query.replaceAll("[^A-Za-z0-9_$]", "");
        }
        for (WorkspaceSymbolInfo info : HLnbSymbolSearch.search(query, HLnbSymbolProvider.projectRoots())) {
            if (isType(info.kind())) {
                result.addResult(new DescriptorImpl(info));
            }
        }
    }

    private static boolean isType(SymbolKind kind) {
        return kind == SymbolKind.CLASS || kind == SymbolKind.INTERFACE || kind == SymbolKind.ENUM
                || kind == SymbolKind.STRUCT;
    }

    @Override
    public void cancel() {
    }

    @Override
    public void cleanup() {
    }

    private static final class DescriptorImpl extends TypeDescriptor {
        private final WorkspaceSymbolInfo info;

        DescriptorImpl(WorkspaceSymbolInfo info) {
            this.info = info;
        }

        @Override
        public String getSimpleName() {
            return info.name();
        }

        @Override
        public String getOuterName() {
            String owner = info.containerName();
            return owner == null || owner.isBlank() || owner.equals(getContextName()) ? null : owner;
        }

        @Override
        public String getTypeName() {
            String outer = getOuterName();
            return outer == null ? info.name() : info.name() + " in " + outer;
        }

        @Override
        public String getContextName() {
            String uri = info.location().uri();
            int slash = uri.lastIndexOf('/');
            String prefix = slash > 0 ? uri.substring(0, slash) : uri;
            int marker = prefix.indexOf("/src/main/hl/");
            if (marker >= 0) {
                return prefix.substring(marker + "/src/main/hl/".length()).replace('/', '.');
            }
            return null;
        }

        @Override
        public Icon getIcon() {
            return ICON;
        }

        @Override
        public String getProjectName() {
            FileObject file = getFileObject();
            if (file == null) {
                return null;
            }
            org.netbeans.api.project.Project project = org.netbeans.api.project.FileOwnerQuery.getOwner(file);
            return project == null ? null
                    : org.netbeans.api.project.ProjectUtils.getInformation(project).getDisplayName();
        }

        @Override
        public Icon getProjectIcon() {
            FileObject file = getFileObject();
            if (file == null) {
                return null;
            }
            org.netbeans.api.project.Project project = org.netbeans.api.project.FileOwnerQuery.getOwner(file);
            return project == null ? null : org.netbeans.api.project.ProjectUtils.getInformation(project).getIcon();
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
    }
}
