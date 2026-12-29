package net.hl.ide.hl4nb.run;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.hl.compiler.ast.HNBlock;
import net.hl.compiler.ast.HNDeclareInvokable;
import net.hl.compiler.ast.HNDeclareMetaPackage;
import net.hl.compiler.ast.HNDeclareType;
import net.hl.compiler.ast.HNImport;
import net.hl.compiler.ast.HNMetaImportPackage;
import net.hl.compiler.ast.HNode;
import net.hl.compiler.parser.HDialectV1;
import net.hl.compiler.stages.HStage01Parser;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.hl.ide.hl4nb.editor.parser.HLnbSilentCompilerLog;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JCompilationUnit;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.source.JTextSourceFactory;

/**
 * Checks whether a HadraLang file can be run as a single file: it either
 * declares a {@code main} method or has top-level executable statements /
 * global initializers (script mode).
 */
public final class HLnbRunSupport {

    private HLnbRunSupport() {
    }

    public static boolean isExecutable(String source) {
        return isExecutable(source, false);
    }

    public static boolean isExecutable(String source, boolean forceV1) {
        String text = source == null ? "" : source;
        try {
            boolean v1 = forceV1 || HDialectV1.isV1(text);
            if (v1) {
                List<String> prepared = HStage01Parser.preprocessSourceTexts(
                        List.of(text), null, true);
                if (!prepared.isEmpty()) {
                    text = prepared.get(0);
                }
            }
            JContext context = HadraLanguageSingleton.HADRA_LANGUAGE.newContext();
            HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
            context.log(log);
            JCompilationUnit unit = new DefaultJCompilationUnit(
                    JTextSourceFactory.fromString(text, "<run-check>.hl"), context);
            if (unit.getAst() instanceof HNBlock) {
                return isExecutable((HNBlock) unit.getAst(), false);
            }
        } catch (Throwable ignored) {
            // A syntactically broken file falls back to the compiler error dialog.
        }
        return false;
    }

    /**
     * Finds the nearest {@code module.hl} descriptor around a source file.
     */
    public static Path findModuleDescriptor(Path source) {
        if (source == null) {
            return null;
        }
        Path dir = Files.isDirectory(source) ? source : source.getParent();
        for (int i = 0; i < 10 && dir != null; i++) {
            Path descriptor = dir.resolve("module.hl");
            if (Files.isRegularFile(descriptor)) {
                return descriptor;
            }
            dir = dir.getParent();
        }
        return null;
    }

    /**
     * Finds the other {@code .hl} files of the {@code src/main/hl} (or
     * {@code src/test/hl}) source root containing the given file, so that
     * types declared in sibling files can be resolved when running one file.
     */
    public static List<Path> findSiblingSources(Path source, Path moduleDescriptor) {
        Path root = null;
        for (Path dir = source.getParent(); dir != null; dir = dir.getParent()) {
            Path parent = dir.getParent();
            if (parent != null && "hl".equals(String.valueOf(dir.getFileName()))
                    && parent.getParent() != null
                    && "src".equals(String.valueOf(parent.getParent().getFileName()))) {
                root = dir;
                break;
            }
        }
        if (root == null) {
            return List.of();
        }
        Path moduleNorm = moduleDescriptor == null ? null : moduleDescriptor.toAbsolutePath().normalize();
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .map(p -> p.toAbsolutePath().normalize())
                    .filter(p -> p.toString().endsWith(".hl"))
                    .filter(p -> !p.equals(source) && !p.equals(moduleNorm))
                    .sorted()
                    .collect(java.util.stream.Collectors.toList());
        } catch (java.io.IOException ex) {
            return List.of();
        }
    }

    private static boolean isExecutable(HNBlock block, boolean typeBody) {
        if (block == null) {
            return false;
        }
        for (HNode statement : block.getStatements()) {
            if (statement == null
                    || statement instanceof HNDeclareMetaPackage
                    || statement instanceof HNMetaImportPackage
                    || statement instanceof HNImport) {
                continue;
            }
            if (statement instanceof HNDeclareInvokable) {
                HNDeclareInvokable invokable = (HNDeclareInvokable) statement;
                if (!invokable.isConstr() && "main".equals(invokable.getName())) {
                    return true;
                }
                continue;
            }
            if (statement instanceof HNDeclareType) {
                HNDeclareType type = (HNDeclareType) statement;
                if (type.getBody() instanceof HNBlock && isExecutable((HNBlock) type.getBody(), true)) {
                    return true;
                }
                continue;
            }
            if (statement instanceof HNBlock) {
                if (isExecutable((HNBlock) statement, typeBody)) {
                    return true;
                }
                continue;
            }
            if (!typeBody) {
                return true;
            }
        }
        return false;
    }
}
