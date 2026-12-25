package net.hl.ide.hl4nb.project;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.ChangeListener;
import org.netbeans.api.java.project.JavaProjectConstants;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.spi.project.ProjectServiceProvider;
import org.netbeans.spi.project.SourceGroupModifierImplementation;
import org.netbeans.spi.project.support.GenericSources;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ChangeSupport;

/**
 * HadraLang source roots for Maven projects.
 *
 * The canonical layout matches hadra-maven-plugin and HOptions:
 * {@code src/main/hl} and {@code src/test/hl}. Source groups are created on
 * demand and listeners are notified when roots are added.
 */
@ProjectServiceProvider(service = {Sources.class, SourceGroupModifierImplementation.class},
        projectType = "org-netbeans-modules-maven")
public class HLSourcesImpl implements Sources, SourceGroupModifierImplementation {

    public static final String TYPE_HADRA = "hadra";
    public static final String NAME_HADRA_SOURCE = "81HadraSourceRoot";
    public static final String NAME_HADRA_TESTSOURCE = "82HadraTestSourceRoot";
    public static final String MAIN_ROOT = "src/main/hl";
    public static final String TEST_ROOT = "src/test/hl";

    private final Project project;
    private final ChangeSupport changeSupport = new ChangeSupport(this);

    public HLSourcesImpl(Project project) {
        this.project = project;
    }

    @Override
    public SourceGroup[] getSourceGroups(String type) {
        if (!TYPE_HADRA.equals(type)) {
            return new SourceGroup[0];
        }
        List<SourceGroup> groups = new ArrayList<>(2);
        addGroupIfRootExists(groups, MAIN_ROOT, NAME_HADRA_SOURCE, "Hadra Sources");
        addGroupIfRootExists(groups, TEST_ROOT, NAME_HADRA_TESTSOURCE, "Hadra Test Sources");
        return groups.toArray(new SourceGroup[0]);
    }

    private void addGroupIfRootExists(List<SourceGroup> groups, String rootPath,
            String name, String displayName) {
        FileObject root = project.getProjectDirectory().getFileObject(rootPath);
        if (root != null && root.isFolder()) {
            groups.add(GenericSources.group(project, root, name, displayName, null, null));
        }
    }

    @Override
    public void addChangeListener(ChangeListener listener) {
        changeSupport.addChangeListener(listener);
    }

    @Override
    public void removeChangeListener(ChangeListener listener) {
        changeSupport.removeChangeListener(listener);
    }

    @Override
    public SourceGroup createSourceGroup(String type, String hint) {
        if (!canCreateSourceGroup(type, hint)) {
            return null;
        }
        String rootPath = JavaProjectConstants.SOURCES_HINT_TEST.equals(hint) ? TEST_ROOT : MAIN_ROOT;
        try {
            FileObject root = FileUtil.createFolder(project.getProjectDirectory(), rootPath);
            changeSupport.fireChange();
            String name = JavaProjectConstants.SOURCES_HINT_TEST.equals(hint)
                    ? NAME_HADRA_TESTSOURCE : NAME_HADRA_SOURCE;
            String displayName = JavaProjectConstants.SOURCES_HINT_TEST.equals(hint)
                    ? "Hadra Test Sources" : "Hadra Sources";
            return GenericSources.group(project, root, name, displayName, null, null);
        } catch (IOException ex) {
            return null;
        }
    }

    @Override
    public boolean canCreateSourceGroup(String type, String hint) {
        return TYPE_HADRA.equals(type)
                && (JavaProjectConstants.SOURCES_HINT_MAIN.equals(hint)
                || JavaProjectConstants.SOURCES_HINT_TEST.equals(hint));
    }
}
