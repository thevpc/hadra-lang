package net.hl.ide.hl4nb.editor.semantic;

import net.hl.compiler.core.HProjectContext;
import net.hl.compiler.core.HadraContext;
import net.hl.compiler.index.HIndexer;
import net.hl.compiler.index.HIndexerImpl;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.thevpc.jeep.JIndexStore;

/**
 * Adapter from the NetBeans project index state to HadraLang's project context.
 */
public class LHnbProjectContext implements HProjectContext {

    private final HadraContext context;
    private final HIndexer indexer;
    private final String rootId;

    public LHnbProjectContext(HadraContext context, HIndexer indexer, String rootId) {
        this.context = context == null ? HadraLanguageSingleton.HADRA_LANGUAGE : context;
        this.indexer = indexer;
        this.rootId = rootId;
    }

    public LHnbProjectContext(JIndexStore indexStore, String rootId) {
        this(HadraLanguageSingleton.HADRA_LANGUAGE, new HIndexerImpl(indexStore), rootId);
    }

    @Override
    public String rootId() {
        return rootId;
    }

    @Override
    public HadraContext languageContext() {
        return context;
    }

    @Override
    public HIndexer indexer() {
        return indexer;
    }
}
