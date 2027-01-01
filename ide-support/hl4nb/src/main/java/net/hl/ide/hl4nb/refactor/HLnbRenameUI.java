package net.hl.ide.hl4nb.refactor;

import java.awt.BorderLayout;
import java.awt.Component;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.ChangeListener;
import org.netbeans.modules.refactoring.api.AbstractRefactoring;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.spi.ui.CustomRefactoringPanel;
import org.netbeans.modules.refactoring.spi.ui.RefactoringUI;
import org.openide.util.HelpCtx;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

/** Rename dialog for HadraLang symbols and files. */
public final class HLnbRenameUI implements RefactoringUI {

    private final HLnbRefactorRequest request;
    private final JTextField field = new JTextField(24);
    private final JPanel panel = new JPanel(new BorderLayout(6, 6));
    private final RenameRefactoring refactoring;

    public HLnbRenameUI(HLnbRefactorRequest request) {
        this.request = request;
        field.setText(request.initialName);
        field.selectAll();
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(new JLabel("New name:"), BorderLayout.WEST);
        panel.add(field, BorderLayout.CENTER);
        this.refactoring = request.isFile()
                ? new RenameRefactoring(Lookups.fixed(request, request.file))
                : new RenameRefactoring(Lookups.fixed(request));
        this.refactoring.setNewName(request.initialName);
    }

    @Override
    public String getName() {
        return request.initialName.isEmpty() ? "Rename" : request.initialName;
    }

    @Override
    public String getDescription() {
        return "Renaming " + request.initialName;
    }

    @Override
    public boolean isQuery() {
        return false;
    }

    @Override
    public CustomRefactoringPanel getPanel(ChangeListener parent) {
        return new CustomRefactoringPanel() {
            @Override
            public void initialize() {
            }

            @Override
            public Component getComponent() {
                return panel;
            }
        };
    }

    @Override
    public Problem setParameters() {
        String name = HLnbRefactorRequest.normalizeName(request, field.getText());
        request.setNewName(name);
        refactoring.setNewName(name);
        String problem = HLnbRefactorRequest.validateNewName(request, name);
        return problem == null ? null : new Problem(true, problem);
    }

    @Override
    public Problem checkParameters() {
        String name = HLnbRefactorRequest.normalizeName(request, field.getText());
        String problem = HLnbRefactorRequest.validateNewName(request, name);
        return problem == null ? null : new Problem(true, problem);
    }

    @Override
    public boolean hasParameters() {
        return true;
    }

    @Override
    public AbstractRefactoring getRefactoring() {
        String name = HLnbRefactorRequest.normalizeName(request, field.getText());
        if (request.getNewName() == null) {
            request.setNewName(name);
        }
        refactoring.setNewName(request.getNewName());
        return refactoring;
    }

    @Override
    public HelpCtx getHelpCtx() {
        return HelpCtx.DEFAULT_HELP;
    }
}
