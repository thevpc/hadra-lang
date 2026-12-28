package net.hl.lsp;

import net.thevpc.nuts.Nuts;
import org.eclipse.lsp4j.jsonrpc.Launcher;
import org.eclipse.lsp4j.launch.LSPLauncher;
import org.eclipse.lsp4j.services.LanguageClient;

import java.io.InputStream;
import java.io.PrintStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Standalone HadraLang LSP server entry point. All diagnostics and logging go
 * to stderr; stdout is reserved for LSP JSON-RPC frames.
 */
public final class HadraLspMain {

    public static final String VERSION = "1.2.0.0";

    private HadraLspMain() {
    }

    public static void main(String[] args) throws Exception {
        boolean offline = false;
        for (String arg : args) {
            if ("--help".equals(arg) || "-h".equals(arg)) {
                System.out.println("hadra-lsp " + VERSION);
                System.out.println("Usage: hadra-lsp [--stdio] [--offline] [--version] [--help]");
                return;
            }
            if ("--version".equals(arg) || "-v".equals(arg)) {
                System.out.println("hadra-lsp " + VERSION);
                return;
            }
            if ("--offline".equals(arg)) {
                offline = true;
            }
        }

        InputStream protocolInput = System.in;
        PrintStream protocolOutput = System.out;
        System.setOut(System.err);

        try {
            initNuts(offline);
        } catch (Throwable error) {
            System.err.println("[hadra-lsp] unable to initialize Nuts workspace: " + error);
        }
        prepareEmbeddedHadraLangJar();

        HadraLspServer server = new HadraLspServer(VERSION);
        server.setExitHandler(() -> System.exit(server.isShutdownRequested() ? 0 : 1));
        Launcher<LanguageClient> launcher = LSPLauncher.createServerLauncher(
                server, protocolInput, protocolOutput);
        server.connect(launcher.getRemoteProxy());
        launcher.startListening().get();
    }

    /**
     * The compiler resolves its standard library from an artifact whose file
     * name matches {@code hadra-lang-<version>.jar}. A fat/executable server
     * jar has all classes in one differently named jar, so extract the embedded
     * original hadra-lang jar to a temporary file and point
     * {@code hadra.lang.library.jar} at it (consumed by
     * {@code HLSPCompiler.compile}). Normal Nuts-launched runs already expose
     * the real artifact and skip this step.
     */
    private static void prepareEmbeddedHadraLangJar() {
        try {
            Class<?> tuple = Class.forName("net.hl.lang.Tuple", false, HadraLspMain.class.getClassLoader());
            java.security.CodeSource cs = tuple.getProtectionDomain().getCodeSource();
            URL location = cs == null ? null : cs.getLocation();
            if (location != null
                    && location.getPath().matches(".*/hadra-lang-[a-zA-Z0-9._-]+[.]jar")) {
                return;
            }
        } catch (Throwable ignore) {
            // fall through to embedded jar extraction
        }
        try {
            URL embedded = HadraLspMain.class.getResource("/net/hl/lsp/embedded/hadra-lang-1.2.0.0.jar");
            if (embedded == null) {
                return;
            }
            Path temp = Files.createTempFile("hadra-lang-", ".jar");
            temp.toFile().deleteOnExit();
            try (InputStream in = embedded.openStream()) {
                Files.copy(in, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            System.setProperty("hadra.lang.library.jar", temp.toAbsolutePath().toString());
        } catch (Throwable error) {
            System.err.println("[hadra-lsp] unable to prepare embedded hadra-lang library: " + error);
        }
    }

    private static void initNuts(boolean offline) {
        List<String> arguments = new ArrayList<>();
        if (offline) {
            arguments.add("--offline");
        }
        arguments.add("--skip-welcome");
        arguments.add("--!progress");
        arguments.add("--color=never");
        arguments.add("--yes");
        arguments.add("--!init-platforms");
        arguments.add("--!init-scripts");
        arguments.add("--!init-launchers");
        arguments.add("--!switch");
        arguments.add("--desktop-launcher=unsupported");
        arguments.add("--menu-launcher=unsupported");
        arguments.add("--user-launcher=unsupported");
        Nuts.require(arguments.toArray(new String[0]));
    }
}
