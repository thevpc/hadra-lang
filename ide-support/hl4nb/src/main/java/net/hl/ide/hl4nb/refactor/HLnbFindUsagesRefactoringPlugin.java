package net.hl.ide.hl4nb.refactor;

import java.util.List;
import net.hl.ide.hl4nb.HLnbDocuments;
import net.hl.lsp.HadraFormatSupport;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.TextDocument;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.netbeans.modules.refactoring.spi.RefactoringElementsBag;
import org.netbeans.modules.refactoring.spi.RefactoringPlugin;
import org.openide.filesystems.FileObject;
import org.openide.text.PositionBounds;

/** Compiler-backed Find Usages (references) query for HadraLang. */
public final class HLnbFindUsagesRefactoringPlugin implements RefactoringPlugin {

    private final WhereUsedQuery query;
    private final HLnbRefactorRequest request;
    private final HadraFormatSupport support = new HadraFormatSupport();
    private volatile boolean canceled;

    public HLnbFindUsagesRefactoringPlugin(WhereUsedQuery query, HLnbRefactorRequest request) {
        this.query = query;
        this.request = request;
    }

    @Override
    public Problem preCheck() {
        if (request.file == null || !request.file.isValid()) {
            return new Problem(true, "The source file no longer exists");
        }
        return null;
    }

    @Override
    public Problem checkParameters() {
        return null;
    }

    @Override
    public Problem fastCheckParameters() {
        return null;
    }

    @Override
    public void cancelRequest() {
        canceled = true;
    }

    @Override
    public Problem prepare(RefactoringElementsBag elements) {
        if (canceled) {
            return new Problem(false, "Canceled");
        }
        try {
            TextDocument document = HLnbDocuments.snapshot(request.file);
            HLnbDocuments.syncOpenDocuments(document);
            int offset = Math.max(0, Math.min(request.offset, document.length()));
            Position position = document.positionAt(offset);
            List<Location> locations = support.references(document, position, true);
            for (Location location : locations) {
                if (canceled) {
                    return new Problem(false, "Canceled");
                }
                FileObject target = HLnbDocuments.fileObjectForUri(location.uri());
                if (target == null) {
                    continue;
                }
                PositionBounds bounds = HLnbDocuments.createBounds(target, location.range());
                String line = HLnbDocuments.annotatedLine(target, location.range());
                String text = target.getNameExt() + ":" + (location.range().start().line() + 1);
                elements.add(query, new HLnbUsageElement(target, bounds, line, text));
            }
            return null;
        } catch (Throwable ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = ex.getClass().getSimpleName();
            }
            return new Problem(true, "Find usages failed: " + message);
        }
    }
}
