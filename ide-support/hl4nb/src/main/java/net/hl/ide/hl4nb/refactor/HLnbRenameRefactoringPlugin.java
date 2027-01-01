package net.hl.ide.hl4nb.refactor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.hl.ide.hl4nb.HLnbDocuments;
import net.hl.lsp.HadraFormatSupport;
import net.hl.lsp.HadraProjectState;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.RenameException;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.spi.RefactoringElementsBag;
import org.netbeans.modules.refactoring.spi.RefactoringPlugin;
import org.openide.filesystems.FileObject;

/** Compiler-backed rename refactoring for symbols, packages and source files. */
public final class HLnbRenameRefactoringPlugin implements RefactoringPlugin {

    private final RenameRefactoring refactoring;
    private final HLnbRefactorRequest request;
    private final HadraFormatSupport support = new HadraFormatSupport();
    private volatile boolean canceled;

    public HLnbRenameRefactoringPlugin(RenameRefactoring refactoring, HLnbRefactorRequest request) {
        this.refactoring = refactoring;
        this.request = request;
    }

    private String newName() {
        String raw = refactoring.getNewName();
        if (raw == null || raw.isBlank()) {
            raw = request.getNewName();
        }
        return HLnbRefactorRequest.normalizeName(request, raw);
    }

    private Problem validationProblem() {
        String name = newName();
        String problem = HLnbRefactorRequest.validateNewName(request, name);
        return problem == null ? null : new Problem(true, problem);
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
        return validationProblem();
    }

    @Override
    public Problem fastCheckParameters() {
        return validationProblem();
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
        Problem problem = preCheck();
        if (problem == null) {
            problem = validationProblem();
        }
        if (problem != null) {
            return problem;
        }
        String name = newName();
        try {
            if (request.isFile()) {
                return prepareFileRename(elements, name);
            }
            return prepareSymbolRename(elements, name);
        } catch (RenameException ex) {
            return new Problem(true, ex.getMessage());
        } catch (Throwable ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = ex.getClass().getSimpleName();
            }
            return new Problem(true, "Rename failed: " + message);
        }
    }

    private Problem prepareFileRename(RefactoringElementsBag elements, String name) throws Exception {
        FileObject file = request.file;
        refactoring.setNewName(name);
        String oldUri = file.toURI().toString();
        String ext = file.getExt();
        if (ext == null || ext.isEmpty()) {
            ext = "hl";
        }
        int slash = oldUri.lastIndexOf('/');
        String newUri = oldUri.substring(0, slash + 1) + name + "." + ext;
        HLnbDocuments.syncOpenDocuments();
        WorkspaceEdit edit;
        try {
            edit = support.willRenameFiles(Map.of(oldUri, newUri), HadraProjectState.openDocuments());
        } catch (Throwable ignored) {
            edit = null;
        }
        if (edit != null) {
            addTextChanges(elements, edit, null, "Rename '" + request.initialName + "' to '" + name + "'");
        }
        return null;
    }

    private Problem prepareSymbolRename(RefactoringElementsBag elements, String name) throws Exception {
        FileObject file = request.file;
        TextDocument document = HLnbDocuments.snapshot(file);
        HLnbDocuments.syncOpenDocuments(document);
        int offset = Math.max(0, Math.min(request.offset, document.length()));
        Position position = document.positionAt(offset);
        WorkspaceEdit edit = support.rename(document, position, name);
        if (edit == null) {
            return new Problem(true, "Nothing to rename at the caret");
        }
        if (canceled) {
            return new Problem(false, "Canceled");
        }
        addTextChanges(elements, edit, document, "Rename '" + request.initialName + "' to '" + name + "'");
        for (Map.Entry<String, String> rename : edit.fileRenames().entrySet()) {
            FileObject source = HLnbDocuments.fileObjectForUri(rename.getKey());
            if (source != null) {
                elements.addFileChange(refactoring, new HLnbFileMoveElement(source, rename.getValue()));
            }
        }
        return null;
    }

    private void addTextChanges(RefactoringElementsBag elements, WorkspaceEdit edit,
                                TextDocument current, String description) {
        if (edit == null || edit.changes().isEmpty()) {
            return;
        }
        for (Map.Entry<String, List<TextEdit>> entry : edit.changes().entrySet()) {
            String uri = entry.getKey();
            FileObject file = HLnbDocuments.fileObjectForUri(uri);
            if (file == null) {
                continue;
            }
            TextDocument document = current != null && uri.equals(current.uri())
                    ? current : HLnbDocuments.documentForUri(uri);
            if (document == null) {
                continue;
            }
            List<HLnbTextChangeElement.Change> changes = new ArrayList<>();
            for (TextEdit textEdit : entry.getValue()) {
                int start = document.offsetAt(textEdit.range().start());
                int end = document.offsetAt(textEdit.range().end());
                start = Math.max(0, Math.min(start, document.length()));
                end = Math.max(start, Math.min(end, document.length()));
                String oldText = document.text().substring(start, end);
                String newText = textEdit.newText() == null ? "" : textEdit.newText();
                if (!oldText.equals(newText)) {
                    changes.add(new HLnbTextChangeElement.Change(start, end, oldText, newText));
                }
            }
            if (!changes.isEmpty()) {
                changes.sort((a, b) -> Integer.compare(b.start, a.start));
                elements.add(refactoring, new HLnbTextChangeElement(file, changes,
                        description + " in " + file.getNameExt()));
            }
        }
    }
}
