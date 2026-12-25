package net.hl.ide.hl4nb;

import net.hl.compiler.core.HadraLanguage;
import net.hl.ide.hl4nb.project.HLnbProjectState;
import net.thevpc.jeep.JIndexStore;
import org.netbeans.api.project.Project;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Process-wide HadraLang language instance and per-project index/completion state.
 */
public final class HadraLanguageSingleton {

    private HadraLanguageSingleton() {
    }

    public static final HadraLanguage HADRA_LANGUAGE = HadraLanguage.getSingleton();

    private static final ConcurrentMap<String, HLnbProjectState> STATES = new ConcurrentHashMap<>();

    public static HLnbProjectState getProjectState(Project project) {
        String id = project.getProjectDirectory().getPath();
        return STATES.computeIfAbsent("project:" + id, key -> new HLnbProjectState(id));
    }

    public static HLnbProjectState getStandaloneState(String documentId) {
        String id = documentId == null || documentId.isEmpty() ? "<memory>" : documentId;
        return STATES.computeIfAbsent("standalone:" + id, key -> new HLnbProjectState(id));
    }

    public static JIndexStore getIndexStoreByProject(Project project) {
        return getProjectState(project).store();
    }
}
