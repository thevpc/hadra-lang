package net.hl.ide.hl4nb.project.templates;

import java.awt.Component;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import net.hl.ide.hl4nb.project.HLSourcesImpl;
import org.netbeans.api.java.project.JavaProjectConstants;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.api.project.Sources;
import org.netbeans.spi.java.project.support.ui.templates.JavaTemplates;
import org.netbeans.spi.project.SourceGroupModifierImplementation;
import org.netbeans.spi.project.ui.templates.support.Templates;
import org.openide.WizardDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataFolder;
import org.openide.loaders.DataObject;

/**
 * New HadraLang file wizard. Uses NetBeans' package chooser against the
 * project's HadraLang source roots ({@code src/main/hl}, {@code src/test/hl})
 * so files are created in the selected package folder and get a matching
 * {@code package} declaration in the generated source.
 */
public final class HLNewFileWizardIterator
        implements WizardDescriptor.InstantiatingIterator<WizardDescriptor> {

    private transient int index;
    private transient WizardDescriptor.Panel<WizardDescriptor>[] panels;
    private transient WizardDescriptor wiz;
    private final transient Set<ChangeListener> listeners = new LinkedHashSet<>();

    public HLNewFileWizardIterator() {
    }

    @SuppressWarnings("unchecked")
    @Override
    public void initialize(WizardDescriptor wiz) {
        this.wiz = wiz;
        this.index = 0;
        Project project = Templates.getProject(wiz);
        if (project == null) {
            throw new IllegalStateException("No project selected for the new HadraLang file");
        }
        SourceGroup[] groups = hadraSourceGroups(project);
        if (groups.length == 0) {
            throw new IllegalStateException(
                    "No HadraLang source folder is available in project "
                            + ProjectUtils.getInformation(project).getDisplayName());
        }
        panels = new WizardDescriptor.Panel[]{
            JavaTemplates.createPackageChooser(project, groups)
        };
        String[] beforeSteps = null;
        Object prop = wiz.getProperty(WizardDescriptor.PROP_CONTENT_DATA);
        if (prop instanceof String[]) {
            beforeSteps = (String[]) prop;
        }
        String[] steps = createSteps(beforeSteps, panels);
        for (int i = 0; i < panels.length; i++) {
            Component c = panels[i].getComponent();
            if (steps[i] == null) {
                steps[i] = c.getName();
            }
            if (c instanceof JComponent) {
                JComponent jc = (JComponent) c;
                jc.putClientProperty(WizardDescriptor.PROP_CONTENT_SELECTED_INDEX, i);
                jc.putClientProperty(WizardDescriptor.PROP_CONTENT_DATA, steps);
            }
        }
    }

    private static SourceGroup[] hadraSourceGroups(Project project) {
        Sources sources = ProjectUtils.getSources(project);
        SourceGroup[] groups = sources.getSourceGroups(HLSourcesImpl.TYPE_HADRA);
        if (groups != null && groups.length > 0) {
            return groups;
        }
        SourceGroupModifierImplementation modifier =
                project.getLookup().lookup(SourceGroupModifierImplementation.class);
        if (modifier != null) {
            SourceGroup created = modifier.createSourceGroup(
                    HLSourcesImpl.TYPE_HADRA, JavaProjectConstants.SOURCES_HINT_MAIN);
            if (created != null) {
                return new SourceGroup[]{created};
            }
        }
        return new SourceGroup[0];
    }

    private static String[] createSteps(String[] before, WizardDescriptor.Panel[] panels) {
        int diff = 0;
        if (before == null) {
            before = new String[0];
        } else if (before.length > 0 && "...".equals(before[before.length - 1])) {
            diff = 1;
        }
        String[] res = new String[(before.length - diff) + panels.length];
        for (int i = 0; i < res.length; i++) {
            if (i < before.length - diff) {
                res[i] = before[i];
            } else {
                res[i] = panels[i - before.length + diff].getComponent().getName();
            }
        }
        return res;
    }

    @Override
    public Set<FileObject> instantiate() throws IOException {
        FileObject dir = Templates.getTargetFolder(wiz);
        String targetName = Templates.getTargetName(wiz);
        FileObject template = Templates.getTemplate(wiz);
        if (dir == null || targetName == null || targetName.trim().isEmpty() || template == null) {
            throw new IOException("No target folder, file name or template selected");
        }
        String packageName = packageNameFor(wiz, dir);
        DataFolder df = DataFolder.findFolder(dir);
        DataObject dTemplate = DataObject.find(template);
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("package", packageName);
        DataObject created = dTemplate.createFromTemplate(df, targetName.trim(), parameters);
        return Collections.singleton(created.getPrimaryFile());
    }

    private static String packageNameFor(WizardDescriptor wiz, FileObject dir) {
        Project project = Templates.getProject(wiz);
        if (project != null) {
            for (SourceGroup group : ProjectUtils.getSources(project)
                    .getSourceGroups(HLSourcesImpl.TYPE_HADRA)) {
                String rel = FileUtil.getRelativePath(group.getRootFolder(), dir);
                if (rel != null) {
                    return rel.replace('/', '.');
                }
            }
        }
        return "";
    }

    @Override
    public void uninitialize(WizardDescriptor wiz) {
        this.wiz = null;
        this.panels = null;
        this.index = 0;
    }

    @Override
    public String name() {
        return "";
    }

    @Override
    public boolean hasNext() {
        return index < panels.length - 1;
    }

    @Override
    public boolean hasPrevious() {
        return index > 0;
    }

    @Override
    public void nextPanel() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        index++;
    }

    @Override
    public void previousPanel() {
        if (!hasPrevious()) {
            throw new NoSuchElementException();
        }
        index--;
    }

    @Override
    public WizardDescriptor.Panel<WizardDescriptor> current() {
        return panels[index];
    }

    @Override
    public void addChangeListener(ChangeListener l) {
        listeners.add(l);
    }

    @Override
    public void removeChangeListener(ChangeListener l) {
        listeners.remove(l);
    }

    protected final void fireChangeEvent() {
        ChangeEvent ev = new ChangeEvent(this);
        for (ChangeListener l : listeners.toArray(new ChangeListener[0])) {
            l.stateChanged(ev);
        }
    }
}
