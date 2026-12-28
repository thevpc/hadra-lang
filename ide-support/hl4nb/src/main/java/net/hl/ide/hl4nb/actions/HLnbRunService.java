package net.hl.ide.hl4nb.actions;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.hl.ide.hl4nb.run.HLnbRunMain;
import net.hl.ide.hl4nb.run.HLnbRunSupport;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.modules.maven.api.NbMavenProject;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.loaders.DataObject;
import org.openide.modules.InstalledFileLocator;
import org.openide.util.RequestProcessor;
import org.openide.util.Utilities;
import org.openide.windows.IOProvider;
import org.openide.windows.InputOutput;
import org.openide.windows.OutputWriter;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/**
 * Runs a single HadraLang file using the compiler embedded in the module.
 */
public final class HLnbRunService {

    private static final String IO_TITLE = "HadraLang";
    private static final RequestProcessor RP = new RequestProcessor("HadraLang Run", 2);

    private HLnbRunService() {
    }

    public static FileObject findActiveFile() {
        FileObject file = Utilities.actionsGlobalContext().lookup(FileObject.class);
        if (file == null) {
            DataObject dataObject = Utilities.actionsGlobalContext().lookup(DataObject.class);
            if (dataObject != null) {
                file = dataObject.getPrimaryFile();
            }
        }
        if (file == null) {
            TopComponent active = WindowManager.getDefault().getRegistry().getActivated();
            if (active != null) {
                file = active.getLookup().lookup(FileObject.class);
                if (file == null) {
                    DataObject dataObject = active.getLookup().lookup(DataObject.class);
                    if (dataObject != null) {
                        file = dataObject.getPrimaryFile();
                    }
                }
            }
        }
        return file;
    }

    public static void run(FileObject file) {
        if (file == null || !"hl".equalsIgnoreCase(file.getExt())) {
            notifyMessage("Open a HadraLang (.hl) file to run.");
            return;
        }
        savePendingChanges(file);
        String source;
        try {
            source = file.asText("UTF-8");
        } catch (IOException ex) {
            notifyMessage("Unable to read " + file.getNameExt() + ": " + ex.getMessage());
            return;
        }
        File physicalFile = toFile(file);
        boolean v1Module = physicalFile != null
                && HLnbRunSupport.findModuleDescriptor(physicalFile.toPath()) != null;
        if (!HLnbRunSupport.isExecutable(source, v1Module)) {
            notifyMessage(file.getNameExt() + " has no main() method and no top-level statements to run.");
            return;
        }
        Project project = FileOwnerQuery.getOwner(file);
        File workDir = project != null ? toFile(project.getProjectDirectory()) : toFile(file.getParent());
        ClasspathResult classpath = buildClasspath(project);
        List<String> command = new ArrayList<>();
        command.add(javaExecutable());
        command.add("-cp");
        command.add(String.join(File.pathSeparator, classpath.entries));
        command.add(HLnbRunMain.class.getName());
        command.add(file.getPath());
        RP.post(() -> execute(file, command, workDir, classpath.tempDir));
    }

    private static void execute(FileObject file, List<String> command, File workDir, File tempDir) {
        InputOutput io = IOProvider.getDefault().getIO(IO_TITLE, true);
        io.select();
        OutputWriter out = io.getOut();
        try {
            out.reset();
            out.println("Running " + file.getNameExt() + "...");
            ProcessBuilder builder = new ProcessBuilder(command);
            if (workDir != null && workDir.isDirectory()) {
                builder.directory(workDir);
            }
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    out.println(stripAnsi(line));
                }
            }
            int exitCode = process.waitFor();
            out.println("Finished with exit code " + exitCode);
        } catch (IOException | InterruptedException ex) {
            out.println("Unable to run " + file.getNameExt() + ": " + ex);
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        } finally {
            deleteRecursively(tempDir);
            out.flush();
            out.close();
        }
    }

    private static String stripAnsi(String line) {
        return line == null ? "" : line.replaceAll("\u001B\\[[0-9;]*[A-Za-z]", "");
    }

    private static void savePendingChanges(FileObject file) {
        try {
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject.getLookup().lookup(EditorCookie.class);
            if (editor != null && editor.isModified()) {
                editor.saveDocument();
            }
        } catch (Throwable ignored) {
            // best effort: run the version on disk if the editor can not be saved
        }
    }

    private static void notifyMessage(String message) {
        DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                message, NotifyDescriptor.INFORMATION_MESSAGE));
    }

    private static File toFile(FileObject fileObject) {
        return fileObject == null ? null : org.openide.filesystems.FileUtil.toFile(fileObject);
    }

    private static String javaExecutable() {
        File java = new File(System.getProperty("java.home", ""), "bin/java");
        if (!java.isFile()) {
            java = new File(System.getProperty("java.home", ""), "bin/java.exe");
        }
        return java.isFile() ? java.getAbsolutePath() : "java";
    }

    private static final class ClasspathResult {
        final List<String> entries = new ArrayList<>();
        File tempDir;
    }

    private static ClasspathResult buildClasspath(Project project) {
        Set<String> entries = new LinkedHashSet<>();
        File moduleLocation = locateModuleLocation();
        if (moduleLocation != null) {
            entries.add(moduleLocation.getAbsolutePath());
            if (moduleLocation.isFile()) {
                File modulesDir = moduleLocation.getParentFile();
                if (modulesDir != null) {
                    collectJars(new File(modulesDir, "ext/net.thevpc.hl.ide.hl4nb"), entries);
                }
            }
        }
        File extDir = locateExtDir();
        if (extDir != null) {
            collectJars(extDir, entries);
        }
        String processClasspath = System.getProperty("java.class.path");
        if (processClasspath != null) {
            for (String item : processClasspath.split(File.pathSeparator)) {
                if (!item.isEmpty()) {
                    entries.add(item);
                }
            }
        }
        if (project != null) {
            addMavenCompileClasspath(project, entries);
        }
        ClasspathResult result = new ClasspathResult();
        boolean copyCreated = false;
        for (String entry : entries) {
            File file = new File(entry);
            if (file.isFile() && "hadra-lang.jar".equals(file.getName())) {
                if (result.tempDir == null) {
                    try {
                        result.tempDir = Files.createTempDirectory("hl4nb-cp-").toFile();
                    } catch (IOException ex) {
                        result.entries.add(entry);
                        continue;
                    }
                }
                File copy = new File(result.tempDir, "hadra-lang-" + hadraLangVersion(file) + ".jar");
                try {
                    if (!copy.exists()) {
                        Files.copy(file.toPath(), copy.toPath());
                    }
                    result.entries.add(copy.getAbsolutePath());
                    copyCreated = true;
                    continue;
                } catch (IOException ex) {
                    // fall back to the original unversioned entry
                }
            }
            result.entries.add(entry);
        }
        if (!copyCreated && result.tempDir != null) {
            deleteRecursively(result.tempDir);
            result.tempDir = null;
        }
        return result;
    }

    private static File locateModuleLocation() {
        try {
            CodeSource source = HLnbRunMain.class.getProtectionDomain().getCodeSource();
            URI location = source == null || source.getLocation() == null ? null : source.getLocation().toURI();
            if (location != null) {
                File locationFile = new File(location);
                if (locationFile.exists()) {
                    return locationFile;
                }
            }
        } catch (Throwable ignored) {
            // fall through to NetBeans locator
        }
        File located = locateInstalled("modules/net-thevpc-hl-ide-hl4nb.jar");
        if (located != null) {
            return located;
        }
        return null;
    }

    private static File locateExtDir() {
        File located = locateInstalled("modules/ext/net.thevpc.hl.ide.hl4nb");
        if (located != null && located.isDirectory()) {
            return located;
        }
        return null;
    }

    private static File locateInstalled(String relativePath) {
        try {
            File file = InstalledFileLocator.getDefault()
                    .locate(relativePath, "net.thevpc.hl.ide.hl4nb", false);
            if (file != null && file.exists()) {
                return file;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        String user = System.getProperty("netbeans.user");
        if (user != null && !user.isBlank()) {
            File file = new File(user, relativePath);
            if (file.exists()) {
                return file;
            }
        }
        return null;
    }

    private static String hadraLangVersion(File jar) {
        try (java.util.jar.JarFile jarFile = new java.util.jar.JarFile(jar)) {
            java.util.jar.JarEntry entry = jarFile.getJarEntry(
                    "META-INF/maven/net.thevpc.hl/hadra-lang/pom.properties");
            if (entry != null) {
                java.util.Properties properties = new java.util.Properties();
                try (java.io.InputStream in = jarFile.getInputStream(entry)) {
                    properties.load(in);
                }
                String version = properties.getProperty("version");
                if (version != null && !version.trim().isEmpty()) {
                    return version.trim();
                }
            }
        } catch (IOException ignored) {
            // use the default version
        }
        return "1.2.0.0";
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static void collectJars(File dir, Set<String> entries) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectJars(child, entries);
            } else if (child.getName().endsWith(".jar")) {
                entries.add(child.getAbsolutePath());
            }
        }
    }

    private static void addMavenCompileClasspath(Project project, Set<String> entries) {
        try {
            NbMavenProject maven = project.getLookup().lookup(NbMavenProject.class);
            if (maven == null) {
                return;
            }
            Method isLoaded = maven.getClass().getMethod("isMavenProjectLoaded");
            if (!Boolean.TRUE.equals(isLoaded.invoke(maven))) {
                return;
            }
            Object mavenProject = maven.getClass().getMethod("getMavenProject").invoke(maven);
            if (mavenProject == null) {
                return;
            }
            Object elements = mavenProject.getClass().getMethod("getCompileClasspathElements").invoke(mavenProject);
            if (elements instanceof Iterable) {
                for (Object item : (Iterable<?>) elements) {
                    if (item != null && !item.toString().isEmpty()) {
                        String path = item.toString();
                        if (new File(path).exists() || Files.isDirectory(java.nio.file.Paths.get(path))) {
                            entries.add(path);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // Maven model may not be loaded yet; embedded runtime is enough for a single file
        }
    }
}
