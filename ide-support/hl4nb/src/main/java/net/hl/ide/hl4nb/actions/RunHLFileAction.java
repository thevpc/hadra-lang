package net.hl.ide.hl4nb.actions;

import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import org.openide.awt.ActionID;
import org.openide.awt.ActionReference;
import org.openide.awt.ActionReferences;
import org.openide.awt.ActionRegistration;
import org.openide.filesystems.FileObject;
import org.openide.util.NbBundle.Messages;

@ActionID(
        category = "Run",
        id = "net.hl.ide.hl4nb.actions.RunHLFileAction"
)
@ActionRegistration(
        displayName = "#CTL_RunHLFileAction"
)
@ActionReferences({
    @ActionReference(path = "Loaders/text/x-hl/Actions", position = 150),
    @ActionReference(path = "Editors/text/x-hl/Popup", position = 100)
})
@Messages("CTL_RunHLFileAction=Run HadraLang File")
public final class RunHLFileAction implements ActionListener {

    private final FileObject context;

    public RunHLFileAction(FileObject context) {
        this.context = context;
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        HLnbRunService.run(context);
    }
}
