package net.hl.ide.hl4nb.run;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.logging.Level;
import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.thevpc.nuts.Nuts;

/**
 * Child-JVM entry point used by the NetBeans Run action. Compiling and running
 * a Hadra file in a separate process keeps user {@code System.exit} calls and
 * blocking console programs out of the NetBeans JVM.
 */
public final class HLnbRunMain {

    private HLnbRunMain() {
    }

    public static void main(String[] args) {
        if (args.length == 0) {
            System.err.println("Usage: HLnbRunMain <file.hl>");
            System.exit(2);
            return;
        }
        Path source = Paths.get(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(source)) {
            System.err.println("HadraLang source file not found: " + source);
            System.exit(2);
            return;
        }
        Path target = null;
        int exitCode = 0;
        try {
            Nuts.require("--offline", "--skip-welcome", "--!progress", "--color=never", "--yes",
                    "--!init-platforms", "--!init-scripts", "--!init-launchers", "--!switch",
                    "--desktop-launcher=unsupported", "--menu-launcher=unsupported", "--user-launcher=unsupported");
            target = Files.createTempDirectory("hl4nb-run-");
            HL hl = new HL(Thread.currentThread().getContextClassLoader(), null);
            hl.setLogLevel(Level.WARNING);
            Path moduleDescriptor = HLnbRunSupport.findModuleDescriptor(source);
            if (moduleDescriptor != null && !moduleDescriptor.toAbsolutePath().normalize().equals(source)) {
                hl.addSourceFile(moduleDescriptor.toString());
            }
            hl.addSourceFile(source.toString());
            for (Path sibling : HLnbRunSupport.findSiblingSources(source, moduleDescriptor)) {
                hl.addSourceFile(sibling.toString());
            }
            hl.setTargetFolder(target.toString());
            hl.addTask(HTask.RUN);
            HProject project = hl.compile();
            if (!project.isSuccessful()) {
                exitCode = 201;
            }
        } catch (Throwable ex) {
            ex.printStackTrace();
            exitCode = 1;
        } finally {
            if (target != null) {
                deleteRecursively(target);
            }
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    private static void deleteRecursively(Path root) {
        try {
            if (!Files.exists(root)) {
                return;
            }
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // best-effort cleanup of the temporary build folder
        }
    }
}
