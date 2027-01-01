package net.hl.ide.hl4nb.refactor;

import org.netbeans.modules.refactoring.api.AbstractRefactoring;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.api.WhereUsedQuery;
import org.netbeans.modules.refactoring.spi.RefactoringPlugin;
import org.netbeans.modules.refactoring.spi.RefactoringPluginFactory;
import org.openide.util.lookup.ServiceProvider;

/** Connects HadraLang refactoring requests to the NetBeans refactoring SPI. */
@ServiceProvider(service = RefactoringPluginFactory.class, position = 10)
public final class HLnbRefactorPluginFactory implements RefactoringPluginFactory {

    @Override
    public RefactoringPlugin createInstance(AbstractRefactoring refactoring) {
        if (refactoring == null) {
            return null;
        }
        HLnbRefactorRequest request = refactoring.getRefactoringSource().lookup(HLnbRefactorRequest.class);
        if (request == null) {
            return null;
        }
        if (refactoring instanceof RenameRefactoring) {
            return new HLnbRenameRefactoringPlugin((RenameRefactoring) refactoring, request);
        }
        if (refactoring instanceof WhereUsedQuery) {
            return new HLnbFindUsagesRefactoringPlugin((WhereUsedQuery) refactoring, request);
        }
        return null;
    }
}
