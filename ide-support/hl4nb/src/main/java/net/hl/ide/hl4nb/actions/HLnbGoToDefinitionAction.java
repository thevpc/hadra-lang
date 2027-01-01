package net.hl.ide.hl4nb.actions;

import java.awt.event.ActionEvent;
import javax.swing.AbstractAction;
import net.hl.ide.hl4nb.HLnbDocuments;
import net.hl.ide.hl4nb.HLnbEditorTarget;
import net.hl.ide.hl4nb.HLnbGoToSupport;
import net.hl.lsp.api.Location;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionReferences;
import org.openide.awt.ActionRegistration;
import org.openide.awt.StatusDisplayer;
import org.openide.util.NbBundle.Messages;

@ActionID(category = "Navigate", id = "net.hl.ide.hl4nb.actions.HLnbGoToDefinitionAction")
@ActionRegistration(displayName = "#CTL_HLnbGoToDefinition")
@ActionReferences({
    @ActionReference(path = "Editors/text/x-hl/Popup", position = 950)
})
@Messages("CTL_HLnbGoToDefinition=Go to Declaration")
public final class HLnbGoToDefinitionAction extends AbstractAction {

    public HLnbGoToDefinitionAction() {
        super("Go to Declaration");
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        HLnbEditorTarget target = HLnbEditorTarget.active();
        if (target == null) {
            StatusDisplayer.getDefault().setStatusText("Open a HadraLang file to navigate.");
            return;
        }
        Location location = HLnbGoToSupport.resolve(target.file, target.offset, HLnbGoToSupport.Mode.DEFINITION);
        if (location == null) {
            StatusDisplayer.getDefault().setStatusText("No declaration found.");
            return;
        }
        HLnbDocuments.openLocation(location);
    }
}
