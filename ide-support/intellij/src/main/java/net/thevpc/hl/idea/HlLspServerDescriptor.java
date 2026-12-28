package net.thevpc.hl.idea;

import java.util.List;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspServerDescriptor;
import com.intellij.platform.lsp.api.customization.LspDocumentColorSupport;
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport;

/**
 * IntelliJ built-in LSP descriptor that launches the standalone HadraLang LSP
 * server over stdio.
 */
public class HlLspServerDescriptor extends LspServerDescriptor {

    public static final String PRESENTABLE_NAME = "HadraLang";
    private final LspSemanticTokensSupport semanticTokensSupport = new HlSemanticTokensSupport();
    private final LspDocumentColorSupport documentColorSupport = new LspDocumentColorSupport();

    public HlLspServerDescriptor(Project project, VirtualFile root) {
        super(project, PRESENTABLE_NAME, root == null ? new VirtualFile[0] : new VirtualFile[]{root});
    }

    @Override
    public boolean isSupportedFile(VirtualFile file) {
        return file != null && !file.isDirectory()
                && HlFiles.isSupportedFileName(file.getName());
    }

    @Override
    public LspSemanticTokensSupport getLspSemanticTokensSupport() {
        return semanticTokensSupport;
    }

    @Override
    public LspDocumentColorSupport getLspDocumentColorSupport() {
        return documentColorSupport;
    }

    @Override
    public String getLanguageId(VirtualFile file) {
        return HlFiles.languageIdForFileName(file == null ? null : file.getName());
    }

    @Override
    public GeneralCommandLine createCommandLine() throws ExecutionException {
        try {
            List<String> command = HlNutsLocator.buildServerCommand();
            GeneralCommandLine commandLine = new GeneralCommandLine(command);
            String basePath = getProject().getBasePath();
            if (basePath != null && !basePath.isBlank()) {
                commandLine.withWorkDirectory(basePath);
            }
            return commandLine;
        } catch (Exception ex) {
            throw new ExecutionException(
                    "Unable to start HadraLang language server: " + ex.getMessage()
                            + "\n\n" + HlNutsLocator.installHelp(),
                    ex);
        }
    }
}
