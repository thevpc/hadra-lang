package net.hl.ide.hl4nb;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.lsp.client.spi.LanguageServerProvider;
import org.netbeans.modules.lsp.client.spi.MultiMimeLanguageServerProvider;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.util.Lookup;

/**
 * Starts the standalone HadraLang LSP server for {@code text/x-hl} files.
 */
public class HLnbLanguageServerProvider implements MultiMimeLanguageServerProvider {

    public static final String MIME_HL = "text/x-hl";
    private static final Logger LOG = Logger.getLogger(HLnbLanguageServerProvider.class.getName());

    @Override
    public Set<String> getMimeTypes() {
        return Set.of(MIME_HL);
    }

    @Override
    public LanguageServerDescription startServer(Lookup lookup) {
        try {
            List<String> command = HLnbNutsLocator.buildServerCommand();
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectError(ProcessBuilder.Redirect.INHERIT);
            org.netbeans.api.project.Project project = lookup == null ? null
                    : lookup.lookup(org.netbeans.api.project.Project.class);
            if (project != null) {
                java.io.File dir = org.openide.filesystems.FileUtil.toFile(project.getProjectDirectory());
                if (dir != null && dir.isDirectory()) {
                    builder.directory(dir);
                }
            }
            Process process = builder.start();
            return LanguageServerDescription.create(
                    process.getInputStream(),
                    process.getOutputStream(),
                    process);
        } catch (IOException ex) {
            String message = "Unable to start the HadraLang language server: " + ex.getMessage()
                    + "\n\n" + HLnbNutsLocator.installHelp();
            LOG.log(Level.WARNING, message, ex);
            notifyProblem(message);
            return null;
        }
    }

    private static void notifyProblem(String message) {
        try {
            DialogDisplayer.getDefault().notifyLater(
                    new NotifyDescriptor.Message(message, NotifyDescriptor.ERROR_MESSAGE));
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to display HadraLang LSP notification", ex);
        }
    }
}
