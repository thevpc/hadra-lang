package net.hl.ide.hl4nb.actions;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionReferences;
import org.openide.awt.ActionRegistration;
import org.openide.util.NbBundle.Messages;

@ActionID(
        category = "Run",
        id = "net.hl.ide.hl4nb.actions.RunActiveHLFileAction"
)
@ActionRegistration(
        displayName = "#CTL_RunActiveHLFileAction"
)
@ActionReferences({
    @ActionReference(path = "Menu/Run", position = 1210),
    @ActionReference(path = "Toolbars/Run", position = 310)
})
@Messages("CTL_RunActiveHLFileAction=Run HadraLang File")
public final class RunActiveHLFileAction implements ActionListener {

    @Override
    public void actionPerformed(ActionEvent ev) {
        HLnbRunService.run(HLnbRunService.findActiveFile());
    }
}
