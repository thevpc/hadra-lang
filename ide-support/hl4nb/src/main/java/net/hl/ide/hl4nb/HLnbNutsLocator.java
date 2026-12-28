package net.hl.ide.hl4nb;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Locates the launcher used to start the standalone HadraLang LSP server.
 *
 * <p>By default the server is resolved through Nuts:
 * {@code net.thevpc.hl:hadra-lsp-server#1.2.0.0}. For development it can also
 * be pointed directly at a jar with {@code -Dhadra.lsp.server=/path/server.jar}
 * or the {@code HADRA_LSP_SERVER} environment variable.</p>
 */
public final class HLnbNutsLocator {

    public static final String SERVER_ID = "net.thevpc.hl:hadra-lsp-server#1.2.0.0";

    private HLnbNutsLocator() {
    }

    public static List<String> buildServerCommand() throws IOException {
        String serverJar = configuredPropertyOrEnv("hadra.lsp.server", "HADRA_LSP_SERVER");
        List<String> command = new ArrayList<>();
        if (serverJar != null && Files.isRegularFile(Path.of(serverJar))) {
            command.add(javaExecutable());
            command.add("-jar");
            command.add(Path.of(serverJar).toAbsolutePath().normalize().toString());
        } else {
            String nuts = findNutsExecutable();
            if (nuts == null) {
                throw new IOException(installHelp());
            }
            command.add(nuts);
            command.add("-B");
            command.add("-y");
            if (isOffline()) {
                command.add("--offline");
            }
            command.add(SERVER_ID);
        }
        command.add("--stdio");
        if (isOffline()) {
            command.add("--offline");
        }
        return command;
    }

    public static String findNutsExecutable() {
        String property = configuredPropertyOrEnv("hadra.nuts", "HADRA_NUTS");
        if (isExecutableFile(property)) {
            return Path.of(property).toAbsolutePath().normalize().toString();
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                if (dir.isBlank()) {
                    continue;
                }
                String found = findInDirectory(Path.of(dir));
                if (found != null) {
                    return found;
                }
            }
        }
        String workspaceBin = System.getenv("NUTS_WORKSPACE_BINDIR");
        if (workspaceBin != null) {
            String found = findInDirectory(Path.of(workspaceBin));
            if (found != null) {
                return found;
            }
        }
        String userHome = System.getProperty("user.home");
        if (userHome != null) {
            String[] roots = {
                    ".local/share/nuts/bin/ws",
                    ".nuts/bin/ws",
                    ".config/nuts/bin/ws"
            };
            for (String root : roots) {
                String found = searchWorkspaceLaunchers(Path.of(userHome, root));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String findInDirectory(Path directory) {
        for (String name : executableNames()) {
            Path candidate = directory.resolve(name);
            if (Files.isRegularFile(candidate) && (isWindows() || Files.isExecutable(candidate))) {
                return candidate.toAbsolutePath().normalize().toString();
            }
        }
        return null;
    }

    private static String searchWorkspaceLaunchers(Path root) {
        if (!Files.isDirectory(root)) {
            return null;
        }
        try (Stream<Path> stream = Files.walk(root, 16)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> executableNames().contains(p.getFileName().toString()))
                    .filter(p -> p.toString().replace('\\', '/').contains("/id/net/thevpc/nuts/nuts/"))
                    .map(p -> p.toAbsolutePath().normalize().toString())
                    .sorted(java.util.Comparator
                            .comparing((String s) -> !s.contains("/default-workspace/"))
                            .thenComparing(java.util.Comparator.naturalOrder()))
                    .findFirst()
                    .orElse(null);
        } catch (IOException ex) {
            return null;
        }
    }

    private static List<String> executableNames() {
        if (isWindows()) {
            return List.of("nuts.cmd", "nuts.bat", "nuts.exe", "nuts");
        }
        return List.of("nuts");
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean isExecutableFile(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        Path path = Path.of(value);
        return Files.isRegularFile(path) && (isWindows() || Files.isExecutable(path));
    }

    private static String javaExecutable() {
        File java = new File(System.getProperty("java.home", ""), "bin/java");
        return java.isFile() ? java.getAbsolutePath() : "java";
    }

    private static boolean isOffline() {
        String value = configuredPropertyOrEnv("hadra.offline", "HADRA_OFFLINE");
        return value != null && Boolean.parseBoolean(value.trim());
    }

    private static String configuredPropertyOrEnv(String property, String env) {
        String value = System.getProperty(property);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return System.getenv(env);
    }

    public static String installHelp() {
        return "HadraLang needs the Hadra LSP server, but neither a Nuts launcher nor a server jar was found.\n\n"
                + "Install Nuts and run 'mvn install' on hadra-lang/ide-support/lsp-hadra, "
                + "or point -Dhadra.lsp.server=/path/to/hadra-lsp-server-1.2.0.0-all.jar "
                + "(or HADRA_LSP_SERVER) at the server jar.";
    }
}
