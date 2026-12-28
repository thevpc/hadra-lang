package net.thevpc.hl.idea;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspServerSupportProvider;

/**
 * Starts one HadraLang LSP server per IntelliJ project when a .hl file is
 * opened.
 */
public final class HlLspServerSupportProvider implements LspServerSupportProvider {

    @Override
    public void fileOpened(Project project, VirtualFile file, LspServerStarter serverStarter) {
        if (project == null || file == null || serverStarter == null) {
            return;
        }
        if (file.isDirectory() || !HlFiles.isSupportedFileName(file.getName())) {
            return;
        }
        VirtualFile root = ProjectUtil.guessProjectDir(project);
        if (root == null) {
            root = file.getParent();
        }
        serverStarter.ensureServerStarted(new HlLspServerDescriptor(project, root));
    }
}
