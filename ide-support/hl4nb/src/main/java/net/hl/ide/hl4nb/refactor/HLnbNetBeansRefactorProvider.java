package net.hl.ide.hl4nb.refactor;

import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.Document;
import net.hl.ide.hl4nb.HLnbDocuments;
import net.hl.lsp.HadraFormatSupport;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.PrepareRename;
import net.hl.lsp.api.RenameException;
import net.hl.lsp.api.TextDocument;
import org.netbeans.modules.editor.NbEditorUtilities;
import org.netbeans.modules.refactoring.spi.ui.ActionsImplementationProvider;
import org.netbeans.modules.refactoring.spi.ui.UI;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.nodes.Node;
import org.openide.util.Lookup;
import org.openide.util.lookup.ServiceProvider;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/** NetBeans Refactor > Rename / Find Usages implementation for HadraLang sources. */
@ServiceProvider(service = ActionsImplementationProvider.class, position = 10)
public final class HLnbNetBeansRefactorProvider extends ActionsImplementationProvider {

    private static final HadraFormatSupport SUPPORT = new HadraFormatSupport();

    private static final class EditorTarget {
        final FileObject file;
        final int offset;

        EditorTarget(FileObject file, int offset) {
            this.file = file;
            this.offset = offset;
        }
    }

    @Override
    public boolean canRename(Lookup lookup) {
        return editorTarget(lookup) != null || fileTarget(lookup) != null;
    }

    @Override
    public void doRename(Lookup lookup) {
        EditorTarget editor = editorTarget(lookup);
        if (editor != null) {
            renameFromEditor(editor);
            return;
        }
        FileObject file = fileTarget(lookup);
        if (file != null) {
            HLnbRefactorRequest request = new HLnbRefactorRequest(
                    HLnbRefactorRequest.Kind.FILE, file, 0, file.getName());
            openRenameUI(request);
        }
    }

    @Override
    public boolean canFindUsages(Lookup lookup) {
        return editorTarget(lookup) != null || fileTarget(lookup) != null;
    }

    @Override
    public void doFindUsages(Lookup lookup) {
        EditorTarget editor = editorTarget(lookup);
        if (editor != null) {
            openFindUsages(editor, initialName(editor));
            return;
        }
        FileObject file = fileTarget(lookup);
        if (file != null) {
            int offset = typeNameOffset(file);
            openFindUsages(new EditorTarget(file, offset), file.getName());
        }
    }

    private void renameFromEditor(EditorTarget target) {
        try {
            TextDocument document = HLnbDocuments.snapshot(target.file);
            HLnbDocuments.syncOpenDocuments(document);
            int offset = Math.max(0, Math.min(target.offset, document.length()));
            Position position = document.positionAt(offset);
            PrepareRename prepared;
            try {
                prepared = SUPPORT.prepareRename(document, position);
            } catch (RenameException refused) {
                showError(refused.getMessage());
                return;
            }
            if (prepared == null) {
                showMessage("Nothing to rename at the caret.");
                return;
            }
            HLnbRefactorRequest request = new HLnbRefactorRequest(
                    HLnbRefactorRequest.Kind.SYMBOL, target.file, offset, prepared.placeholder());
            openRenameUI(request);
        } catch (Throwable ex) {
            showError("Rename is not available: " + errorMessage(ex));
        }
    }

    private void openRenameUI(HLnbRefactorRequest request) {
        SwingUtilities.invokeLater(() -> UI.openRefactoringUI(new HLnbRenameUI(request),
                TopComponent.getRegistry().getActivated()));
    }

    private void openFindUsages(EditorTarget target, String initialName) {
        try {
            TextDocument document = HLnbDocuments.snapshot(target.file);
            HLnbDocuments.syncOpenDocuments(document);
            int offset = Math.max(0, Math.min(target.offset, document.length()));
            HLnbRefactorRequest request = new HLnbRefactorRequest(
                    HLnbRefactorRequest.Kind.SYMBOL, target.file, offset, initialName);
            SwingUtilities.invokeLater(() -> UI.openRefactoringUI(new HLnbFindUsagesUI(request),
                    TopComponent.getRegistry().getActivated()));
        } catch (Throwable ex) {
            showError("Find Usages is not available: " + errorMessage(ex));
        }
    }

    private static String initialName(EditorTarget target) {
        try {
            TextDocument document = HLnbDocuments.snapshot(target.file);
            String name = wordAt(document.text(), target.offset);
            if (!name.isEmpty()) {
                return name;
            }
            try {
                PrepareRename prepared = SUPPORT.prepareRename(document,
                        document.positionAt(Math.max(0, Math.min(target.offset, document.length()))));
                if (prepared != null && !prepared.placeholder().isEmpty()) {
                    return prepared.placeholder();
                }
            } catch (Throwable ignored) {
                // library/keyword or not renamable: use the word/file name
            }
            return target.file.getName();
        } catch (Throwable ignored) {
            return target.file.getName();
        }
    }

    private static int typeNameOffset(FileObject file) {
        try {
            TextDocument document = HLnbDocuments.snapshot(file);
            String name = file.getName();
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?<![\\w$])" + java.util.regex.Pattern.quote(name) + "(?![\\w$])")
                    .matcher(document.text());
            return m.find() ? m.start() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String wordAt(String text, int offset) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int at = Math.max(0, Math.min(offset, text.length()));
        int start = at;
        while (start > 0 && isIdent(text.charAt(start - 1))) {
            start--;
        }
        int end = at;
        while (end < text.length() && isIdent(text.charAt(end))) {
            end++;
        }
        return start == end ? "" : text.substring(start, end);
    }

    private static boolean isIdent(char c) {
        return Character.isJavaIdentifierPart(c) || c == '$';
    }

    private EditorTarget editorTarget(Lookup lookup) {
        try {
            EditorCookie editor = lookup == null ? null : lookup.lookup(EditorCookie.class);
            JEditorPane pane = null;
            if (editor != null) {
                JEditorPane[] panes = editor.getOpenedPanes();
                if (panes != null && panes.length > 0) {
                    pane = panes[0];
                }
            }
            FileObject file = lookup == null ? null : lookup.lookup(FileObject.class);
            if (pane == null && lookup != null) {
                DataObject dataObject = lookup.lookup(DataObject.class);
                if (dataObject != null) {
                    editor = dataObject.getLookup().lookup(EditorCookie.class);
                    if (editor != null) {
                        JEditorPane[] panes = editor.getOpenedPanes();
                        if (panes != null && panes.length > 0) {
                            pane = panes[0];
                        }
                    }
                    if (file == null) {
                        file = dataObject.getPrimaryFile();
                    }
                }
            }
            if (pane == null) {
                TopComponent active = TopComponent.getRegistry().getActivated();
                if (active != null) {
                    pane = active.getLookup().lookup(JEditorPane.class);
                    if (pane == null) {
                        editor = active.getLookup().lookup(EditorCookie.class);
                        if (editor != null) {
                            JEditorPane[] panes = editor.getOpenedPanes();
                            if (panes != null && panes.length > 0) {
                                pane = panes[0];
                            }
                        }
                    }
                    if (file == null) {
                        DataObject dataObject = active.getLookup().lookup(DataObject.class);
                        if (dataObject == null && pane != null && pane.getDocument() != null) {
                            file = NbEditorUtilities.getFileObject(pane.getDocument());
                        }
                        if (dataObject != null) {
                            file = dataObject.getPrimaryFile();
                        }
                    }
                }
            }
            if (pane == null || pane.getDocument() == null) {
                return null;
            }
            Document doc = pane.getDocument();
            FileObject fromDocument = NbEditorUtilities.getFileObject(doc);
            if (fromDocument != null) {
                file = fromDocument;
            }
            if (!HLnbDocuments.isHadra(file)) {
                return null;
            }
            return new EditorTarget(file, pane.getCaretPosition());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static FileObject fileTarget(Lookup lookup) {
        if (lookup == null) {
            return null;
        }
        List<FileObject> files = new java.util.ArrayList<>(lookup.lookupAll(FileObject.class));
        if (files.isEmpty()) {
            DataObject dataObject = lookup.lookup(DataObject.class);
            if (dataObject != null) {
                files.add(dataObject.getPrimaryFile());
            }
        }
        if (files.isEmpty()) {
            List<Node> nodes = new java.util.ArrayList<>(lookup.lookupAll(Node.class));
            if (nodes.size() == 1) {
                DataObject dataObject = nodes.get(0).getCookie(DataObject.class);
                if (dataObject != null) {
                    files.add(dataObject.getPrimaryFile());
                }
            }
        }
        files.removeIf(f -> !HLnbDocuments.isHadra(f));
        return files.size() == 1 ? files.get(0) : null;
    }

    private static void showMessage(String message) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(message,
                NotifyDescriptor.INFORMATION_MESSAGE));
    }

    private static void showError(String message) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(message,
                NotifyDescriptor.ERROR_MESSAGE));
    }

    private static String errorMessage(Throwable ex) {
        String message = ex == null ? null : ex.getMessage();
        return message == null || message.isBlank() ? String.valueOf(ex) : message;
    }
}
