package net.hl.ide.hl4nb.refactor;

import java.awt.Component;
import javax.swing.JPanel;
import javax.swing.event.ChangeListener;
import org.netbeans.modules.refactoring.api.AbstractRefactoring;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.netbeans.modules.refactoring.spi.ui.CustomRefactoringPanel;
import org.netbeans.modules.refactoring.spi.ui.RefactoringUI;
import org.openide.util.HelpCtx;
import org.openide.util.lookup.Lookups;

/** Find Usages query for HadraLang symbols. */
public final class HLnbFindUsagesUI implements RefactoringUI {

    private final HLnbRefactorRequest request;
    private final WhereUsedQuery query;

    public HLnbFindUsagesUI(HLnbRefactorRequest request) {
        this.request = request;
        this.query = new WhereUsedQuery(Lookups.fixed(request));
    }

    @Override
    public String getName() {
        return request.initialName.isEmpty() ? "Find Usages" : request.initialName;
    }

    @Override
    public String getDescription() {
        return "Usages of " + request.initialName;
    }

    @Override
    public boolean isQuery() {
        return true;
    }

    @Override
    public CustomRefactoringPanel getPanel(ChangeListener parent) {
        return new CustomRefactoringPanel() {
            @Override
            public void initialize() {
            }

            @Override
            public Component getComponent() {
                return new JPanel();
            }
        };
    }

    @Override
    public Problem setParameters() {
        return null;
    }

    @Override
    public Problem checkParameters() {
        return null;
    }

    @Override
    public boolean hasParameters() {
        return false;
    }

    @Override
    public AbstractRefactoring getRefactoring() {
        return query;
    }

    @Override
    public HelpCtx getHelpCtx() {
        return HelpCtx.DEFAULT_HELP;
    }
}
