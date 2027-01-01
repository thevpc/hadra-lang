package net.hl.ide.hl4nb;

import javax.swing.JEditorPane;
import javax.swing.text.Document;
import org.netbeans.modules.editor.NbEditorUtilities;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/** The active HadraLang editor pane and caret offset. */
public final class HLnbEditorTarget {

    public final FileObject file;
    public final int offset;

    HLnbEditorTarget(FileObject file, int offset) {
        this.file = file;
        this.offset = offset;
    }

    public static HLnbEditorTarget active() {
        try {
            TopComponent active = WindowManager.getDefault().getRegistry().getActivated();
            if (active == null) {
                return null;
            }
            JEditorPane pane = active.getLookup().lookup(JEditorPane.class);
            FileObject file = null;
            DataObject dataObject = active.getLookup().lookup(DataObject.class);
            if (dataObject != null) {
                file = dataObject.getPrimaryFile();
            }
            if (pane == null) {
                EditorCookie editor = active.getLookup().lookup(EditorCookie.class);
                if (editor == null && dataObject != null) {
                    editor = dataObject.getLookup().lookup(EditorCookie.class);
                }
                if (editor != null) {
                    JEditorPane[] panes = editor.getOpenedPanes();
                    if (panes != null && panes.length > 0) {
                        pane = panes[0];
                    }
                }
            }
            if (pane == null || pane.getDocument() == null) {
                return null;
            }
            Document document = pane.getDocument();
            FileObject fromDocument = NbEditorUtilities.getFileObject(document);
            if (fromDocument != null) {
                file = fromDocument;
            }
            if (!HLnbDocuments.isHadra(file)) {
                return null;
            }
            return new HLnbEditorTarget(file, pane.getCaretPosition());
        } catch (Throwable ignored) {
            return null;
        }
    }
}
