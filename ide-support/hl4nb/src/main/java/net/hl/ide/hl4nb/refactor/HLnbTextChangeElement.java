package net.hl.ide.hl4nb.refactor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.text.BadLocationException;
import javax.swing.text.StyledDocument;
import org.netbeans.modules.refactoring.spi.SimpleRefactoringElementImplementation;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.NbDocument;
import org.openide.text.PositionBounds;
import org.openide.text.PositionRef;
import org.openide.util.Lookup;

/** Applies a group of non-overlapping text replacements to one open document (with undo). */
public final class HLnbTextChangeElement extends SimpleRefactoringElementImplementation {

    public static final class Change {
        public final int start;
        public final int end;
        public final String oldText;
        public final String newText;

        public Change(int start, int end, String oldText, String newText) {
            this.start = start;
            this.end = end;
            this.oldText = oldText == null ? "" : oldText;
            this.newText = newText == null ? "" : newText;
        }
    }

    private final FileObject file;
    private final List<Change> changes;
    private final String description;

    public HLnbTextChangeElement(FileObject file, List<Change> changes, String description) {
        this.file = file;
        this.changes = new ArrayList<>(changes == null ? List.of() : changes);
        this.changes.sort((a, b) -> {
            int c = Integer.compare(b.start, a.start);
            return c != 0 ? c : Integer.compare(b.end, a.end);
        });
        this.description = description == null ? "Change " + file.getNameExt() : description;
    }

    public FileObject getFile() {
        return file;
    }

    public List<Change> getChanges() {
        return Collections.unmodifiableList(changes);
    }

    @Override
    public String getText() {
        return description;
    }

    @Override
    public String getDisplayText() {
        return description;
    }

    @Override
    public void performChange() {
        run(true);
    }

    @Override
    public void undoChange() {
        run(false);
    }

    private void run(boolean forward) {
        try {
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject == null ? null : dataObject.getLookup().lookup(EditorCookie.class);
            StyledDocument document = editor == null ? null : editor.openDocument();
            if (document == null) {
                return;
            }
            List<Change> order = new ArrayList<>(changes);
            if (!forward) {
                Collections.reverse(order);
            }
            NbDocument.runAtomic(document, () -> {
                for (Change change : order) {
                    try {
                        if (forward) {
                            replace(document, change.start, change.end, change.newText);
                        } else {
                            replace(document, change.start, change.start + change.newText.length(), change.oldText);
                        }
                    } catch (BadLocationException ex) {
                        throw new IllegalStateException("Cannot update " + file.getNameExt() + ": " + ex.getMessage(), ex);
                    }
                }
            });
        } catch (IOException | IllegalStateException ex) {
            throw new IllegalStateException("Cannot update " + file.getNameExt() + ": " + ex.getMessage(), ex);
        }
    }

    private static void replace(StyledDocument document, int start, int end, String text) throws BadLocationException {
        int length = document.getLength();
        int safeStart = Math.max(0, Math.min(start, length));
        int safeEnd = Math.max(safeStart, Math.min(end, length));
        if (safeEnd > safeStart) {
            document.remove(safeStart, safeEnd - safeStart);
        }
        if (text != null && !text.isEmpty()) {
            document.insertString(safeStart, text, null);
        }
    }

    @Override
    public Lookup getLookup() {
        return Lookup.EMPTY;
    }

    @Override
    public FileObject getParentFile() {
        return file;
    }

    @Override
    public PositionBounds getPosition() {
        if (changes.isEmpty()) {
            return null;
        }
        Change change = changes.get(0);
        try {
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject == null ? null : dataObject.getLookup().lookup(EditorCookie.class);
            CloneableEditorSupport support = file.getLookup().lookup(CloneableEditorSupport.class);
            if (support == null) {
                return null;
            }
            StyledDocument document = editor == null ? null : editor.openDocument();
            int length = document == null ? Integer.MAX_VALUE : document.getLength();
            int start = Math.max(0, Math.min(change.start, length));
            int end = Math.max(start, Math.min(change.end, length));
            PositionRef begin = support.createPositionRef(start, javax.swing.text.Position.Bias.Forward);
            PositionRef finish = support.createPositionRef(end, javax.swing.text.Position.Bias.Forward);
            return new PositionBounds(begin, finish);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
