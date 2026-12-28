package net.hl.ide.hl4nb.editor;

import javax.swing.Action;
import javax.swing.text.TextAction;
import org.netbeans.editor.ext.ExtKit;
import org.netbeans.modules.editor.NbEditorKit;

/**
 * NetBeans editor kit for HadraLang. Syntax coloring comes from the TextMate
 * grammar plus semantic tokens supplied by the Hadra LSP server.
 */
public class HLEditorKit extends NbEditorKit {

    @Override
    public String getContentType() {
        return HLnbLanguageConfig.HADRALANG_MIME_TYPE;
    }

    @Override
    protected Action[] createActions() {
        Action toggleComment = new ExtKit.ToggleCommentAction("//");
        return TextAction.augmentList(super.createActions(), new Action[]{toggleComment});
    }
}
