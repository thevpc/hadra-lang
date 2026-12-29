package net.hl.ide.hl4nb.project;

import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.spi.project.ProjectServiceProvider;
import org.netbeans.spi.project.ui.PrivilegedTemplates;

/**
 * New File templates shown first for HadraLang source folders.
 */
@ProjectServiceProvider(service = PrivilegedTemplates.class,
        projectType = "org-netbeans-modules-maven")
public class HLPrivilegedTemplates implements PrivilegedTemplates {

    private final Project project;

    public HLPrivilegedTemplates(Project project) {
        this.project = project;
    }

    @Override
    public String[] getPrivilegedTemplates() {
        if (ProjectUtils.getSources(project).getSourceGroups(HLSourcesImpl.TYPE_HADRA).length > 0) {
            return new String[]{
                "Templates/Hadra/HLNewClass.hl",
                "Templates/Hadra/HLNewScript.hl",
                "Templates/Hadra/HLNewFile.hl",
                "Templates/Other/Folder"
            };
        }
        return new String[0];
    }
}
