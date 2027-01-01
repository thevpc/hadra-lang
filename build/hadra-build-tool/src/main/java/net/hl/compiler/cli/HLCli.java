package net.hl.compiler.cli;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.hl.compiler.module.HModuleBlock;
import net.hl.compiler.module.HSyncMaven;
import net.hl.compiler.stages.HStage01Parser;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * The `hl` command line (doc/spec/HL-CLI.md): {@code hl [global options] <command> [command options] [arguments]}.
 * <p>
 * The commands are {@code new build run test clean deps check sync-maven check-maven publish}; the flag-only form of earlier versions
 * ({@code hl [--run] [--java|--c|--cpp|--cs] files…}) is still accepted with a deprecation warning. Compiling and running are done in this JVM;
 * {@code test} and {@code publish} hand the generated Maven poms to Maven (dependency resolution, JUnit Platform through Surefire, deployment).
 * <p>
 * Exit codes: 0 success, 1 failure (compile error, failing tests, ...), 2 usage error, 3 {@code check-maven} found drift.
 */
public final class HLCli {
    public static final int OK = 0;
    public static final int FAILURE = 1;
    public static final int USAGE = 2;
    public static final int DRIFT = 3;

    private static final List<String> COMMANDS = Arrays.asList("new", "build", "run", "test", "clean", "deps", "check", "sync-maven", "check-maven", "publish", "completion");

    private final Path cwd;
    private final PrintStream out;
    private final PrintStream err;

    // global options
    private Path root;
    private boolean incremental;
    private boolean quiet;
    private boolean verbose;
    private boolean offline;
    private String format = "text";
    // command options
    private final List<String> moduleSelectors = new ArrayList<>();
    private final List<String> targets = new ArrayList<>();
    private final List<String> positional = new ArrayList<>();
    private final List<String> programArgs = new ArrayList<>();
    private String testFilter;
    private boolean skipTests;
    private boolean sign;
    private boolean singleFile;
    private boolean workspace;
    private boolean contracts;
    private boolean legacyRun;
    private boolean legacyClean;

    public HLCli(Path cwd, PrintStream out, PrintStream err) {
        this.cwd = cwd.toAbsolutePath().normalize();
        this.out = out;
        this.err = err;
    }

    /** runs the command line and returns the exit code */
    public static int run(String[] args, Path cwd, PrintStream out, PrintStream err) {
        return new HLCli(cwd, out, err).execute(Arrays.asList(args));
    }

    public int execute(List<String> args) {
        String command;
        try {
            command = parse(args);
        } catch (UsageException ex) {
            err.println("hl: " + ex.getMessage());
            err.println("usage: hl [-r <dir>] [-i] [-q|-v] <" + String.join("|", COMMANDS) + "> [options] [arguments]   (hl help)");
            return USAGE;
        }
        try {
            switch (command) {
                case "help":
                    help();
                    return OK;
                case "version":
                    out.println("hl 1.2.0.0 (Hadra Lang)");
                    return OK;
                case "new":
                    return doNew();
                case "build":
                    return doBuild(false);
                case "run":
                    return doBuild(true);
                case "test":
                    return doTest();
                case "clean":
                    return doClean();
                case "deps":
                    return doDeps();
                case "check":
                    return doCheck();
                case "sync-maven":
                    return doSyncMaven("sync");
                case "check-maven":
                    return doSyncMaven("check");
                case "publish":
                    return doPublish();
                case "completion":
                    return doCompletion();
                default:
                    return doLegacy();
            }
        } catch (UsageException ex) {
            err.println("hl: " + ex.getMessage());
            return USAGE;
        } catch (IOException | RuntimeException ex) {
            err.println("hl: " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()));
            return FAILURE;
        }
    }

    // ------------------------------------------------------------------------------------------------------------ parsing

    private static final class UsageException extends RuntimeException {
        UsageException(String message) {
            super(message);
        }
    }

    private String parse(List<String> args) {
        String command = null;
        boolean afterDash = false;
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if (afterDash) {
                programArgs.add(a);
                continue;
            }
            if (a.equals("--")) {
                afterDash = true;
                continue;
            }
            if (a.startsWith("-") && a.length() > 1) {
                switch (a) {
                    case "-r":
                    case "--root":
                        root = cwd.resolve(value(args, ++i, a)).normalize();
                        break;
                    case "-i":
                    case "--incremental":
                        incremental = true;
                        break;
                    case "-q":
                    case "--quiet":
                        quiet = true;
                        break;
                    case "-v":
                    case "--verbose":
                        verbose = true;
                        break;
                    case "--offline":
                        offline = true;
                        break;
                    case "--format":
                        format = value(args, ++i, a);
                        if (!format.equals("text") && !format.equals("json")) {
                            throw new UsageException("--format is text or json, not " + format);
                        }
                        break;
                    case "--module":
                        moduleSelectors.add(value(args, ++i, a));
                        break;
                    case "--tests":
                        testFilter = value(args, ++i, a);
                        break;
                    case "--skip-tests":
                        skipTests = true;
                        break;
                    case "--sign":
                        sign = true;
                        break;
                    case "--single-file":
                        singleFile = true;
                        break;
                    case "--workspace":
                        workspace = true;
                        break;
                    case "--contracts":
                        contracts = true;
                        break;
                    case "--java":
                    case "--c":
                    case "--cpp":
                    case "--c++":
                    case "--cs":
                    case "--c#":
                        targets.add(a);
                        break;
                    case "--run":
                        legacyRun = true;
                        break;
                    case "--clean":
                        legacyClean = true;
                        break;
                    case "--version":
                        return "version";
                    case "-h":
                    case "--help":
                        return "help";
                    default:
                        throw new UsageException("unknown option " + a);
                }
                continue;
            }
            if (command == null && positional.isEmpty() && COMMANDS.contains(a)) {
                command = a;
            } else if (command == null && positional.isEmpty() && a.equals("help")) {
                return "help";
            } else {
                positional.add(a);
            }
        }
        if (command == null) {
            if (positional.isEmpty() && !legacyRun && !legacyClean && targets.isEmpty()) {
                return "help";
            }
            return "legacy";
        }
        if (targets.size() > 1) {
            throw new UsageException("only one target at a time: " + targets);
        }
        if (!targets.isEmpty() && !targets.get(0).equals("--java")
                && (command.equals("sync-maven") || command.equals("check-maven") || command.equals("publish") || command.equals("test"))) {
            throw new UsageException(command + " is for the Java backend only, not " + targets.get(0));
        }
        if (singleFile && workspace) {
            throw new UsageException("--single-file and --workspace exclude each other");
        }
        return command;
    }

    private static String value(List<String> args, int i, String option) {
        if (i >= args.size()) {
            throw new UsageException(option + " needs a value");
        }
        return args.get(i);
    }

    private void help() {
        out.println("hl - the Hadra Lang tool");
        out.println();
        out.println("usage: hl [-r <dir>] [-i] [-q|-v] <command> [options] [arguments] [-- program arguments]");
        out.println();
        out.println("  new <group:artifact[#version]> [--single-file|--workspace]   create a project");
        out.println("  build [--module <m>]... [target] [files...]                  compile the module(s), or the given files");
        out.println("  run [--module <m>] [target] [files...] [-- args...]          build, then run main");
        out.println("  test [--module <m>]... [--tests <pattern>]                   run the tests under src/test/hl (JUnit Platform, through Maven)");
        out.println("  clean [--module <m>]                                         remove the build output");
        out.println("  deps [--module <m>]                                          print the merged dependencies");
        out.println("  check [--contracts] [files...]                               warnings of the module block; the roles and contracts");
        out.println("  sync-maven                                                   write the Maven poms from the module blocks");
        out.println("  check-maven                                                  detect drift between the poms and the module blocks");
        out.println("  publish [--sign] [--skip-tests]                              build, test, then deploy (Maven)");
        out.println("  completion <bash|zsh|fish>                                    print a shell completion script");
        out.println();
        out.println("targets: --java (default), --c, --cpp, --cs.   exit codes: 0 ok, 1 failure, 2 usage, 3 pom drift");
    }

    // ------------------------------------------------------------------------------------------------------------ hl new

    private int doNew() throws IOException {
        if (positional.size() != 1) {
            throw new UsageException("hl new needs the coordinates, quoted: hl new \"com.example:hello#1.0\"");
        }
        HModuleBlock.Coordinate c;
        try {
            c = HModuleBlock.Coordinate.parse(positional.get(0));
        } catch (IllegalArgumentException ex) {
            throw new UsageException("bad coordinates: " + ex.getMessage());
        }
        String version = c.version == null ? "1.0" : c.version;
        String coords = c.group + ":" + c.artifact + "#" + version;
        if (singleFile) {
            Path file = cwd.resolve(c.artifact + ".hl");
            if (Files.exists(file)) {
                err.println("hl new: " + file + " exists");
                return FAILURE;
            }
            write(file, "def module \"" + coords + "\" { }\n\n" + helloMain(c.artifact, null));
            out.println("created " + cwd.relativize(file));
            return OK;
        }
        Path dir = cwd.resolve(c.artifact);
        if (Files.exists(dir) && !isEmptyDir(dir)) {
            err.println("hl new: " + dir + " exists and is not empty");
            return FAILURE;
        }
        if (workspace) {
            write(dir.resolve("module.hl"), "def module \"" + coords + "\" {\n    modules { \"app\" }\n}\n");
            createModule(dir.resolve("app"), c.group, "app", version);
            out.println("created " + cwd.relativize(dir) + " (a workspace with the module app)");
        } else {
            createModule(dir, c.group, c.artifact, version);
            out.println("created " + cwd.relativize(dir));
        }
        return OK;
    }

    private void createModule(Path dir, String group, String artifact, String version) throws IOException {
        write(dir.resolve("module.hl"), "def module \"" + group + ":" + artifact + "#" + version + "\" { }\n");
        String pkg = packageName(group, artifact);
        Path src = dir.resolve("src/main/hl/" + pkg.replace('.', '/'));
        write(src.resolve("Main.hl"), "def package " + pkg + ";\n\n" + helloMain(artifact, pkg));
        Files.createDirectories(dir.resolve("src/test/hl"));
    }

    private static String helloMain(String artifact, String pkg) {
        return "fun Void main(String[] args) {\n    println(\"Hello from " + artifact + "\");\n}\n";
    }

    /** `com.example` + `hello-lib` is `com.example.hello_lib`: a character that is not valid in a package name becomes `_` */
    static String packageName(String group, String artifact) {
        StringBuilder sb = new StringBuilder();
        for (String part : (group + "." + artifact).split("\\.")) {
            if (part.isEmpty()) {
                continue;
            }
            StringBuilder p = new StringBuilder();
            for (int i = 0; i < part.length(); i++) {
                char ch = part.charAt(i);
                p.append(i == 0 ? (Character.isJavaIdentifierStart(ch) ? ch : '_') : (Character.isJavaIdentifierPart(ch) ? ch : '_'));
            }
            if (sb.length() > 0) {
                sb.append('.');
            }
            sb.append(p);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------------------ modules

    /** a module folder: `module.hl`, `src/main/hl`, `src/test/hl` */
    static final class Module {
        final Path dir;
        final HModuleBlock block;

        Module(Path dir, HModuleBlock block) {
            this.dir = dir;
            this.block = block;
        }

        String name() {
            return dir.getFileName() == null ? dir.toString() : dir.getFileName().toString();
        }

        String coordinates() {
            return block == null || block.identity == null ? null : block.identity.group + ":" + block.identity.artifact;
        }

        boolean isAggregator() {
            return block != null && !block.modules.isEmpty();
        }

        Path main() {
            return dir.resolve("src/main/hl");
        }

        Path test() {
            return dir.resolve("src/test/hl");
        }
    }

    private static HModuleBlock readBlock(Path moduleHl) throws IOException {
        return HModuleBlock.parseHeader(new String(Files.readAllBytes(moduleHl), StandardCharsets.UTF_8));
    }

    /** the outermost folder up the tree that has a `module.hl`, else the start folder when it has one, else null */
    private Path findRoot() {
        if (root != null) {
            return root;
        }
        Path found = null;
        for (Path p = cwd; p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("module.hl"))) {
                found = p;
            }
        }
        return found;
    }

    /** every module under {@code rootDir}, the aggregators included, children after their parent */
    private List<Module> loadModules(Path rootDir) throws IOException {
        List<Module> all = new ArrayList<>();
        collect(rootDir, all, new ArrayList<>());
        return all;
    }

    private void collect(Path dir, List<Module> all, List<Path> seen) throws IOException {
        if (seen.contains(dir)) {
            return;
        }
        seen.add(dir);
        Path moduleHl = dir.resolve("module.hl");
        if (!Files.isRegularFile(moduleHl)) {
            return;
        }
        HModuleBlock block = readBlock(moduleHl);
        Module m = new Module(dir, block);
        all.add(m);
        if (block != null) {
            List<Path> children = new ArrayList<>();
            List<Path> excluded = new ArrayList<>();
            for (String entry : block.modules) {
                boolean ex = entry.startsWith("!");
                String pattern = ex ? entry.substring(1) : entry;
                for (Path p : expand(dir, pattern)) {
                    (ex ? excluded : children).add(p);
                }
            }
            children.removeAll(excluded);
            for (Path child : children) {
                collect(child, all, seen);
            }
        }
    }

    /** a folder name, or a glob (`*`, `?`) over the folders of {@code dir} */
    private static List<Path> expand(Path dir, String pattern) throws IOException {
        List<Path> out = new ArrayList<>();
        if (pattern.contains("*") || pattern.contains("?")) {
            java.nio.file.PathMatcher matcher = dir.getFileSystem().getPathMatcher("glob:" + pattern);
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    if (Files.isDirectory(p) && matcher.matches(dir.relativize(p))) {
                        out.add(p.normalize());
                    }
                }
            }
            Collections.sort(out);
        } else {
            out.add(dir.resolve(pattern).normalize());
        }
        return out;
    }

    /** the modules to act on: those selected with `--module`, else every buildable (non aggregator) module under the root */
    private List<Module> selectModules(boolean withDependencies) throws IOException {
        Path rootDir = findRoot();
        if (rootDir == null) {
            throw new UsageException("no module.hl here or above; give files, or use `hl new`");
        }
        List<Module> all = loadModules(rootDir);
        List<Module> chosen = new ArrayList<>();
        if (moduleSelectors.isEmpty()) {
            for (Module m : all) {
                if (!m.isAggregator()) {
                    chosen.add(m);
                }
            }
            // started from a child folder of a workspace: only that module, unless --root was given
            if (root == null && !cwd.equals(rootDir)) {
                List<Module> here = new ArrayList<>();
                for (Module m : chosen) {
                    if (cwd.startsWith(m.dir)) {
                        here.add(m);
                    }
                }
                if (!here.isEmpty()) {
                    chosen = here;
                }
            }
        } else {
            for (String sel : moduleSelectors) {
                Module found = null;
                for (Module m : all) {
                    if (m.name().equals(sel) || sel.equals(m.coordinates()) || m.dir.equals(rootDir.resolve(sel).normalize())) {
                        found = m;
                    }
                }
                if (found == null) {
                    throw new UsageException("no module " + sel + " (modules: " + names(all) + ")");
                }
                chosen.add(found);
            }
        }
        if (chosen.isEmpty()) {
            throw new UsageException("no module to build under " + rootDir);
        }
        return order(chosen, all, withDependencies);
    }

    private static String names(List<Module> all) {
        List<String> n = new ArrayList<>();
        for (Module m : all) {
            n.add(m.name());
        }
        return String.join(", ", n);
    }

    /** a module after the workspace modules it depends on (by `group:artifact`); {@code withDependencies}: those are added when missing */
    private static List<Module> order(List<Module> chosen, List<Module> all, boolean withDependencies) {
        Map<String, Module> byCoords = new LinkedHashMap<>();
        for (Module m : all) {
            if (m.coordinates() != null) {
                byCoords.put(m.coordinates(), m);
            }
        }
        List<Module> result = new ArrayList<>();
        for (Module m : chosen) {
            visit(m, byCoords, chosen, withDependencies, result, new ArrayList<>());
        }
        return result;
    }

    private static void visit(Module m, Map<String, Module> byCoords, List<Module> chosen, boolean withDeps, List<Module> result, List<Module> stack) {
        if (result.contains(m)) {
            return;
        }
        if (stack.contains(m)) {
            throw new IllegalStateException("modules depend on each other: " + m.name());
        }
        stack.add(m);
        if (m.block != null) {
            for (HModuleBlock.Dep d : m.block.deps) {
                Module dep = byCoords.get(d.coordinate.group + ":" + d.coordinate.artifact);
                if (dep != null && dep != m && (withDeps || chosen.contains(dep))) {
                    visit(dep, byCoords, chosen, withDeps, result, stack);
                }
            }
        }
        stack.remove(m);
        result.add(m);
    }

    // ------------------------------------------------------------------------------------------------------------ build and run

    private int doBuild(boolean run) throws IOException {
        List<String> files = new ArrayList<>(positional);
        if (!files.isEmpty()) {
            return compile(files, run, null, Collections.<Path>emptyList());
        }
        List<Module> modules = selectModules(true);
        if (run && modules.size() > 1 && moduleSelectors.isEmpty()) {
            err.println("hl run: several modules (" + names(modules) + "): choose one with --module");
            return FAILURE;
        }
        List<Path> classpath = new ArrayList<>();
        int code = OK;
        for (int i = 0; i < modules.size() && code == OK; i++) {
            Module m = modules.get(i);
            boolean last = i == modules.size() - 1;
            if (!quiet) {
                out.println("[hl] " + (run && last ? "running " : "building ") + m.name() + (m.coordinates() == null ? "" : " (" + m.coordinates() + ")"));
            }
            code = compile(Collections.singletonList(m.dir.toString()), run && last, m, classpath);
            if (code == OK) {
                classpath.add(m.dir.resolve("target/hl/classes"));
            }
        }
        if (code == OK) {
            writeWorkspaceSbom();
        }
        return code;
    }

    /** an aggregator root gets a merged CycloneDX SBOM of its modules and their dependencies (HL-MODULES-DESIGN §7) */
    private void writeWorkspaceSbom() {
        try {
            Path rootDir = findRoot();
            if (rootDir == null) {
                return;
            }
            Path rootModule = rootDir.resolve("module.hl");
            if (!Files.isRegularFile(rootModule)) {
                return;
            }
            HModuleBlock rootBlock = readBlock(rootModule);
            if (rootBlock == null || rootBlock.identity == null || rootBlock.modules.isEmpty()) {
                return;
            }
            List<String> components = new ArrayList<>();
            for (Module m : loadModules(rootDir)) {
                if (m.isAggregator() || m.block == null || m.block.identity == null) {
                    continue;
                }
                HModuleBlock.Coordinate c = m.block.identity;
                StringBuilder comp = new StringBuilder();
                comp.append("{\"type\": \"library\", \"group\": \"").append(jsonText(c.group))
                        .append("\", \"name\": \"").append(jsonText(c.artifact)).append("\", \"version\": \"").append(jsonText(c.version == null ? "1.0" : c.version))
                        .append("\", \"purl\": \"pkg:maven/").append(jsonText(c.group)).append("/").append(jsonText(c.artifact)).append("@")
                        .append(jsonText(c.version == null ? "1.0" : c.version)).append("\", \"properties\": [{\"name\": \"hl:module\", \"value\": \"true\"}]}");
                components.add(comp.toString());
                Path moduleBom = m.dir.resolve("target/sbom.json");
                if (Files.isRegularFile(moduleBom)) {
                    String bom = Files.readString(moduleBom);
                    String key = "\"components\": [";
                    int at = bom.indexOf(key);
                    int end = bom.lastIndexOf(']');
                    if (at >= 0 && end > at + key.length()) {
                        String inner = bom.substring(at + key.length(), end).trim();
                        if (!inner.isEmpty()) {
                            components.add(inner);
                        }
                    }
                }
            }
            Path out = rootDir.resolve("target/sbom.json");
            Files.createDirectories(out.getParent());
            StringBuilder x = new StringBuilder();
            x.append("{\n  \"bomFormat\": \"CycloneDX\",\n  \"specVersion\": \"1.5\",\n  \"version\": 1,\n");
            x.append("  \"metadata\": {\"component\": {\"type\": \"application\", \"group\": \"").append(jsonText(rootBlock.identity.group))
                    .append("\", \"name\": \"").append(jsonText(rootBlock.identity.artifact)).append("\", \"version\": \"")
                    .append(jsonText(rootBlock.identity.version == null ? "1.0" : rootBlock.identity.version)).append("\"}},\n");
            x.append("  \"components\": [").append(String.join(", ", components)).append("]\n}\n");
            Files.write(out, x.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ex) {
            if (!quiet) {
                err.println("hl: cannot write the workspace SBOM: " + ex.getMessage());
            }
        }
    }

    private static String jsonText(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c == '\r') {
                b.append("\\r");
            } else if (c == '\t') {
                b.append("\\t");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private int compile(List<String> sources, boolean run, Module module, List<Path> extraClasspath) {
        net.thevpc.nuts.Nuts.require("-y");// the compiler runs inside a Nuts workspace (an in-memory one when none is installed)
        HL hl = HL.create();
        for (String s : sources) {
            hl.addSourceFile(cwd.resolve(s).normalize().toString());
        }
        if (module != null) {
            hl.setProjectRoot(module.dir.toString());
            hl.setTargetFolder(module.dir.resolve("target").toString());
        } else if (root != null) {
            hl.setProjectRoot(root.toString());
        }
        for (Path p : extraClasspath) {
            hl.addClassPathItem(p.toString());
        }
        List<HModuleBlock.Dep> deps = declaredDependencies(sources, module);
        List<Path> resolvedJars = new ArrayList<>();
        if (!deps.isEmpty()) {
            List<Path> jars = resolveDependencies(deps, module == null ? cwd : module.dir);
            if (jars == null) {
                return FAILURE;
            }
            resolvedJars.addAll(jars);
            for (Path jar : jars) {
                hl.addClassPathItem(jar.toString());
            }
            // `@auto def deps`: the default environment the dependency publishes (`def import`, `def syntax`) applies to this module
            for (HModuleBlock.Dep d : deps) {
                if (d.auto) {
                    List<String> env = environmentOf(d, jars);
                    if (env == null || env.isEmpty()) {
                        err.println("hl: `@auto def deps` " + d.coordinate.group + ":" + d.coordinate.artifact + "#" + d.coordinate.version
                                + ": the module publishes no default environment (no `def import` or `def syntax` in its module file)");
                        return FAILURE;
                    }
                    for (String line : env) {
                        String body = line.replaceAll(";\\s*$", "").trim();
                        if (body.startsWith("def import ")) {
                            hl.addImplicitImport(body.substring("def import ".length()).trim());
                        } else if (body.startsWith("def syntax ")) {
                            hl.addImplicitSyntax(body.substring("def syntax ".length()).trim().replace("\"", ""));
                        }
                    }
                }
            }
        }
        if (!checkPrivatePackageImports(sources, module, resolvedJars)) {
            return FAILURE;
        }
        hl.setIncremental(incremental);
        hl.setLogLevel(verbose ? Level.INFO : quiet ? Level.SEVERE : Level.WARNING);// the compiler's own progress lines only when asked
        hl.setProgramArgs(programArgs);
        String target = targets.isEmpty() ? "--java" : targets.get(0);
        hl.addTask(target.equals("--c") ? HTask.C : target.equals("--cpp") || target.equals("--c++") ? HTask.CPP
                : target.equals("--cs") || target.equals("--c#") ? HTask.CS : HTask.JAVA);
        hl.addTask(HTask.COMPILE);
        if (run) {
            hl.addTask(HTask.RUN);
        }
        // the dependencies are on the class path (above): the header the compiler builds from the module block must not import them again
        String oldSkip = System.getProperty("hl.skipDeps");
        System.setProperty("hl.skipDeps", "true");
        HProject project;
        try {
            project = hl.compile();
        } finally {
            if (oldSkip == null) {
                System.clearProperty("hl.skipDeps");
            } else {
                System.setProperty("hl.skipDeps", oldSkip);
            }
        }
        if (!project.isSuccessful()) {
            err.println("hl: compilation failed with " + project.getErrorCount() + (project.getErrorCount() == 1 ? " error" : " errors"));
            return FAILURE;
        }
        return OK;
    }

    /** the dependencies (compile and runtime scopes) declared by the module block, or by the header constructs of the given files */
    private List<HModuleBlock.Dep> declaredDependencies(List<String> sources, Module module) {
        List<HModuleBlock.Dep> out = new ArrayList<>();
        List<Path> headers = new ArrayList<>();
        if (module != null) {
            headers.add(module.dir.resolve("module.hl"));
        } else {
            for (String src : sources) {
                try {
                    sourcesOf(cwd.resolve(src).normalize(), headers);
                } catch (IOException ex) {
                    // reported by the compiler
                }
            }
        }
        for (Path h : headers) {
            try {
                HModuleBlock b = HModuleBlock.parseHeader(new String(Files.readAllBytes(h), StandardCharsets.UTF_8));
                if (b != null) {
                    for (HModuleBlock.Dep d : b.deps) {
                        HModuleBlock.Dep r = b.resolved(d);
                        if (!r.scope.equals("test") && !r.optional) {
                            out.add(r);
                        }
                    }
                }
            } catch (IOException | RuntimeException ex) {
                // the compiler reports a bad header
            }
        }
        // a workspace module that is built by this run is not fetched
        return out;
    }

    /**
     * The jar files of the dependencies and what they depend on, from the local Maven repository: Maven itself resolves them
     * ({@code dependency:build-classpath} over a small pom), so versions, transitive dependencies and exclusions follow Maven's rules.
     * Null (an error was printed) when they cannot be resolved.
     */
    private List<Path> resolveDependencies(List<HModuleBlock.Dep> deps, Path workDir) {
        List<HModuleBlock.Dep> external = new ArrayList<>();
        for (HModuleBlock.Dep d : deps) {
            if (d.coordinate.version != null && !isWorkspaceModule(d)) {
                external.add(d);
            }
        }
        if (external.isEmpty()) {
            return new ArrayList<>();
        }
        if (offline) {
            List<Path> locked = lockedDependencies(external, workDir);
            if (locked != null) {
                return locked;
            }
        }
        try {
            Path tmp = Files.createTempDirectory("hl-deps");
            StringBuilder pom = new StringBuilder("<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
                    + "<groupId>hl.tmp</groupId><artifactId>deps</artifactId><version>1</version><dependencies>");
            for (HModuleBlock.Dep d : external) {
                pom.append("<dependency><groupId>").append(d.coordinate.group).append("</groupId><artifactId>").append(d.coordinate.artifact)
                        .append("</artifactId><version>").append(d.coordinate.version).append("</version>");
                if (d.coordinate.classifier != null) {
                    pom.append("<classifier>").append(d.coordinate.classifier).append("</classifier>");
                }
                if (!d.without.isEmpty()) {
                    pom.append("<exclusions>");
                    for (String w : d.without) {
                        String[] ga = w.split(":");
                        pom.append("<exclusion><groupId>").append(ga[0]).append("</groupId><artifactId>").append(ga.length > 1 ? ga[1] : "*").append("</artifactId></exclusion>");
                    }
                    pom.append("</exclusions>");
                }
                pom.append("</dependency>");
            }
            pom.append("</dependencies></project>");
            Files.write(tmp.resolve("pom.xml"), pom.toString().getBytes(StandardCharsets.UTF_8));
            Path outFile = tmp.resolve("classpath.txt");
            List<String> cmd = new ArrayList<>(Arrays.asList("mvn", "-B", "-q", "-f", tmp.resolve("pom.xml").toString(), "dependency:build-classpath",
                    "-Dmdep.outputFile=" + outFile, "-Dmdep.includeScope=runtime"));
            if (offline) {
                cmd.add(1, "-o");
            }
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String log = new String(readAll(p.getInputStream()), StandardCharsets.UTF_8);
            if (p.waitFor() != 0 || !Files.isRegularFile(outFile)) {
                err.println("hl: cannot resolve the dependencies " + describe(external) + (offline ? " (offline)" : "") + ":");
                for (String line : log.split("\n")) {
                    if (line.startsWith("[ERROR]")) {
                        err.println("  " + line);
                        break;
                    }
                }
                return null;
            }
            List<Path> jars = new ArrayList<>();
            String cp = new String(Files.readAllBytes(outFile), StandardCharsets.UTF_8).trim();
            for (String item : cp.split(java.io.File.pathSeparator)) {
                if (!item.isEmpty()) {
                    jars.add(Path.of(item));
                }
            }
            return jars;
        } catch (IOException ex) {
            err.println("hl: cannot resolve the dependencies " + describe(external) + ": " + ex.getMessage() + " (is `mvn` on the PATH?)");
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Offline cache consumption: a module's `target/hl/lock.tson` names the exact resolved jars and hashes of its dependencies.
     * When every requested external coordinate is locked and every file still exists with its recorded SHA-256, reuse those jars
     * without invoking Maven. A missing/invalid/stale entry returns null so resolution can fall back to Maven's local repository.
     */
    private List<Path> lockedDependencies(List<HModuleBlock.Dep> external, Path workDir) {
        Path lock = workDir.resolve("target/hl/lock.tson");
        if (!Files.isRegularFile(lock)) {
            return null;
        }
        String json;
        try {
            json = new String(Files.readAllBytes(lock), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
        java.util.regex.Pattern obj = java.util.regex.Pattern.compile("\\{[^{}]*\\}");
        java.util.Map<String, String> files = new java.util.LinkedHashMap<>();
        String depsPart = json;
        int jarsAt = json.indexOf("\"jars\"");
        if (jarsAt >= 0) {
            depsPart = json.substring(0, jarsAt);
        }
        java.util.regex.Matcher dm = obj.matcher(depsPart);
        while (dm.find()) {
            String item = dm.group();
            String coord = lockField(item, "coordinate");
            String file = lockField(item, "file");
            String hash = lockField(item, "sha256");
            if (coord != null && file != null && hashMatches(Path.of(file), hash)) {
                files.put(coord, file);
            }
        }
        for (HModuleBlock.Dep d : external) {
            String coord = d.coordinate.group + ":" + d.coordinate.artifact
                    + (d.coordinate.version == null ? "" : "#" + d.coordinate.version);
            if (!files.containsKey(coord)) {
                return null;
            }
        }
        List<Path> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        if (jarsAt >= 0) {
            java.util.regex.Matcher jm = obj.matcher(json.substring(jarsAt));
            while (jm.find()) {
                String item = jm.group();
                String path = lockField(item, "path");
                String hash = lockField(item, "sha256");
                if (path != null && hashMatches(Path.of(path), hash) && seen.add(path)) {
                    out.add(Path.of(path));
                }
            }
        }
        if (out.isEmpty()) {
            out.addAll(new java.util.LinkedHashSet<>(files.values()).stream().map(Path::of).collect(java.util.stream.Collectors.toList()));
        }
        for (Path jar : out) {
            if (!Files.isRegularFile(jar)) {
                return null;
            }
        }
        return out.isEmpty() ? null : out;
    }

    private static String lockField(String object, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(object);
        if (!m.find()) {
            return null;
        }
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static boolean hashMatches(Path file, String expected) {
        if (!Files.isRegularFile(file)) {
            return false;
        }
        if (expected == null || expected.isEmpty()) {
            return true;
        }
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(Files.readAllBytes(file));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return expected.equalsIgnoreCase(hex.toString());
        } catch (Exception ex) {
            return false;
        }
    }

    /** `@private def package p;` hides p from other modules: reject imports of such a package from other workspace modules or dependency jars. */
    private boolean checkPrivatePackageImports(List<String> sources, Module current, List<Path> jars) {
        java.util.Set<String> privatePackages = new java.util.LinkedHashSet<>();
        java.util.Map<String, String> notExported = new java.util.LinkedHashMap<>();
        java.util.regex.Pattern pp = java.util.regex.Pattern.compile("@private\\s+def\\s+package\\s+([A-Za-z_][\\w.]*)");
        Path rootDir = findRoot();
        if (rootDir != null) {
            try {
                for (Module m : loadModules(rootDir)) {
                    if (m == current) {
                        continue;
                    }
                    List<Path> files = new ArrayList<>();
                    sourcesOf(m.dir, files);
                    for (Path f : files) {
                        java.util.regex.Matcher matcher = pp.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                        while (matcher.find()) {
                            privatePackages.add(matcher.group(1));
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }
        for (Path jar : jars) {
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
                java.util.jar.JarEntry e = jf.getJarEntry("META-INF/hl/index.tson");
                if (e != null) {
                    String json = new String(readAll(jf.getInputStream(e)), StandardCharsets.UTF_8);
                    privatePackages.addAll(jsonStringArray(json, "privatePackages"));
                }
                java.util.jar.JarEntry moduleInfo = jf.getJarEntry("module-info.class");
                if (moduleInfo != null) {
                    try {
                        java.lang.module.ModuleDescriptor md = java.lang.module.ModuleDescriptor.read(
                                java.nio.ByteBuffer.wrap(readAll(jf.getInputStream(moduleInfo))));
                        java.util.Set<String> exported = new java.util.HashSet<>();
                        for (java.lang.module.ModuleDescriptor.Exports ex : md.exports()) {
                            if (!ex.isQualified()) {
                                exported.add(ex.source());
                            }
                        }
                        java.util.Enumeration<java.util.jar.JarEntry> entries = jf.entries();
                        while (entries.hasMoreElements()) {
                            String name = entries.nextElement().getName();
                            if (!name.endsWith(".class") || name.equals("module-info.class") || name.contains("META-INF/versions/")) {
                                continue;
                            }
                            int slash = name.lastIndexOf('/');
                            if (slash > 0) {
                                String pkg = name.substring(0, slash).replace('/', '.');
                                if (!exported.contains(pkg)) {
                                    notExported.putIfAbsent(pkg, md.name());
                                }
                            }
                        }
                    } catch (RuntimeException | IOException ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
        }
        if (privatePackages.isEmpty() && notExported.isEmpty()) {
            return true;
        }
        List<Path> files = new ArrayList<>();
        for (String s : sources) {
            try {
                sourcesOf(cwd.resolve(s).normalize(), files);
            } catch (IOException ignored) {
            }
        }
        java.util.regex.Pattern importPattern = java.util.regex.Pattern.compile("(?m)^\\s*import\\s+([A-Za-z_$][A-Za-z0-9_$.*]*)\\s*;");
        for (Path f : files) {
            String text;
            try {
                text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                continue;
            }
            java.util.regex.Matcher im = importPattern.matcher(text);
            while (im.find()) {
                String target = im.group(1);
                for (String priv : privatePackages) {
                    if (target.equals(priv) || target.startsWith(priv + ".")) {
                        err.println("hl: package " + priv + " is private and not exported by its module (imported from " + displayPath(f) + ")");
                        return false;
                    }
                }
                for (java.util.Map.Entry<String, String> ex : notExported.entrySet()) {
                    String pkg = ex.getKey();
                    if (target.equals(pkg) || target.startsWith(pkg + ".")) {
                        err.println("hl: package " + pkg + " is not exported by module " + ex.getValue()
                                + " (imported from " + displayPath(f) + ")");
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** the `def import` / `def syntax` lines a dependency publishes: its module file (a workspace module) or `META-INF/hl/env.hl` of its jar */
    private List<String> environmentOf(HModuleBlock.Dep d, List<Path> jars) {
        Path rootDir = findRoot();
        try {
            if (rootDir != null) {
                for (Module m : loadModules(rootDir)) {
                    if ((d.coordinate.group + ":" + d.coordinate.artifact).equals(m.coordinates())) {
                        return net.hl.compiler.parser.HDialectV1.environmentLines(
                                new String(Files.readAllBytes(m.dir.resolve("module.hl")), StandardCharsets.UTF_8));
                    }
                }
            }
            String prefix = d.coordinate.artifact + "-" + d.coordinate.version;
            for (Path jar : jars) {
                String name = jar.getFileName().toString();
                if (name.startsWith(prefix) && name.endsWith(".jar") && Files.isRegularFile(jar)) {
                    try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
                        java.util.jar.JarEntry e = jf.getJarEntry("META-INF/hl/env.hl");
                        if (e != null) {
                            List<String> lines = new ArrayList<>();
                            for (String line : new String(readAll(jf.getInputStream(e)), StandardCharsets.UTF_8).split("\\n")) {
                                if (!line.trim().isEmpty()) {
                                    lines.add(line.trim());
                                }
                            }
                            return lines;
                        }
                        java.util.jar.JarEntry index = jf.getJarEntry("META-INF/hl/index.tson");
                        if (index != null) {
                            List<String> lines = readIndexEnvironment(jf.getInputStream(index));
                            if (!lines.isEmpty()) {
                                return lines;
                            }
                        }
                    }
                }
            }
        } catch (IOException ex) {
            return null;
        }
        return null;
    }

    /** the default environment from `META-INF/hl/index.tson` (`imports` and `syntax` arrays), used when a jar has no env.hl */
    static List<String> readIndexEnvironment(java.io.InputStream in) throws IOException {
        String json = new String(readAll(in), StandardCharsets.UTF_8);
        List<String> out = new ArrayList<>();
        for (String target : jsonStringArray(json, "imports")) {
            out.add("def import " + target + ";");
        }
        for (String target : jsonStringArray(json, "syntax")) {
            out.add("def syntax " + target + ";");
        }
        return out;
    }

    private static List<String> jsonStringArray(String json, String key) {
        List<String> out = new ArrayList<>();
        if (json == null) {
            return out;
        }
        int at = json.indexOf("\"" + key + "\"");
        if (at < 0) {
            return out;
        }
        int open = json.indexOf('[', at + key.length() + 2);
        if (open < 0) {
            return out;
        }
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        boolean inString = false;
        boolean escaped = false;
        for (int i = open + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    switch (c) {
                        case 'n': cur.append('\n'); break;
                        case 'r': cur.append('\r'); break;
                        case 't': cur.append('\t'); break;
                        default: cur.append(c); break;
                    }
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                    out.add(cur.toString());
                    cur.setLength(0);
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                if (depth == 0) {
                    break;
                }
                depth--;
            }
        }
        return out;
    }

    private boolean isWorkspaceModule(HModuleBlock.Dep d) {
        Path rootDir = findRoot();
        if (rootDir == null) {
            return false;
        }
        try {
            for (Module m : loadModules(rootDir)) {
                if ((d.coordinate.group + ":" + d.coordinate.artifact).equals(m.coordinates())) {
                    return true;
                }
            }
        } catch (IOException ex) {
            return false;
        }
        return false;
    }

    private static String describe(List<HModuleBlock.Dep> deps) {
        List<String> n = new ArrayList<>();
        for (HModuleBlock.Dep d : deps) {
            n.add(d.coordinate.group + ":" + d.coordinate.artifact + "#" + d.coordinate.version);
        }
        return String.join(", ", n);
    }

    private static byte[] readAll(java.io.InputStream in) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
        }
        return b.toByteArray();
    }

    // ------------------------------------------------------------------------------------------------------------ completion

    private int doCompletion() {
        if (positional.size() != 1) {
            throw new UsageException("hl completion needs a shell: bash, zsh or fish");
        }
        String commands = "new build run test clean deps check sync-maven check-maven publish completion help version";
        String options = "--root --incremental --quiet --verbose --offline --format --module --tests --skip-tests --sign --single-file --workspace --contracts --java --c --cpp --c++ --cs --c# --run --clean --help --version";
        switch (positional.get(0)) {
            case "bash":
                out.println("_hl() {");
                out.println("  local cur=\"${COMP_WORDS[COMP_CWORD]}\"");
                out.println("  if [ \"$COMP_CWORD\" -eq 1 ]; then");
                out.println("    COMPREPLY=( $(compgen -W \"" + commands + "\" -- \"$cur\") )");
                out.println("  else");
                out.println("    COMPREPLY=( $(compgen -W \"" + options + "\" -- \"$cur\") )");
                out.println("  fi");
                out.println("}");
                out.println("complete -F _hl hl");
                return OK;
            case "zsh":
                out.println("#compdef hl");
                out.println("_hl() {");
                out.println("  local -a commands options");
                out.println("  commands=(" + commands + ")");
                out.println("  options=(" + options + ")");
                out.println("  if (( CURRENT == 2 )); then _describe 'hl command' commands; else compadd -- $options; fi");
                out.println("}");
                out.println("compdef _hl hl");
                return OK;
            case "fish":
                out.println("complete -c hl -n '__fish_use_subcommand' -a '" + commands + "'");
                for (String opt : new String[]{"-s r -l root -r", "-s i -l incremental", "-s q -l quiet", "-s v -l verbose",
                        "-l offline", "-l format -r", "-l module -r", "-l tests -r", "-l skip-tests", "-l sign",
                        "-l single-file", "-l workspace", "-l contracts", "-l java", "-l c", "-l cpp", "-l cs",
                        "-l run", "-l clean", "-s h -l help", "-l version"}) {
                    out.println("complete -c hl " + opt);
                }
                return OK;
            default:
                throw new UsageException("hl completion shell is bash, zsh or fish, not " + positional.get(0));
        }
    }

    // ------------------------------------------------------------------------------------------------------------ clean

    private int doClean() throws IOException {
        if (!positional.isEmpty()) {
            for (String f : positional) {
                deleteTree(cwd.resolve(f).resolveSibling("target"));
            }
            return OK;
        }
        for (Module m : selectModules(false)) {
            deleteTree(m.dir.resolve("target"));
            if (!quiet) {
                out.println("[hl] cleaned " + m.name());
            }
        }
        return OK;
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // ------------------------------------------------------------------------------------------------------------ deps, check, maven

    private List<String> moduleDirsForMaven() throws IOException {
        List<String> dirs = new ArrayList<>();
        if (!positional.isEmpty()) {
            for (String p : positional) {
                dirs.add(cwd.resolve(p).normalize().toString());
            }
            return dirs;
        }
        Path rootDir = findRoot();
        if (rootDir == null) {
            dirs.add(cwd.toString());// a folder with single-file projects
        } else if (moduleSelectors.isEmpty()) {
            dirs.add(rootDir.toString());
        } else {
            for (Module m : selectModules(false)) {
                dirs.add(m.dir.toString());
            }
        }
        return dirs;
    }

    private int doDeps() throws IOException {
        if (format.equals("json")) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"modules\": [");
            boolean firstModule = true;
            for (String d : moduleDirsForMaven()) {
                Path dir = java.nio.file.Paths.get(d);
                List<HModuleBlock.Merged> entries;
                try {
                    entries = HSyncMaven.depsEntries(dir);
                } catch (IllegalStateException ex) {
                    err.println(ex.getMessage());
                    return FAILURE;
                }
                if (!firstModule) {
                    sb.append(", ");
                }
                firstModule = false;
                sb.append("{\"path\": \"").append(jsonText(displayPath(dir))).append("\", \"dependencies\": [");
                for (int i = 0; i < entries.size(); i++) {
                    HModuleBlock.Merged m = entries.get(i);
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append("{\"coordinate\": \"").append(jsonText(m.dep.coordinate.toString()))
                            .append("\", \"scope\": \"").append(jsonText(m.dep.scope))
                            .append("\", \"optional\": ").append(m.dep.optional)
                            .append(", \"file\": \"").append(jsonText(m.file)).append("\"}");
                }
                sb.append("]}");
            }
            sb.append("]\n}");
            out.println(sb);
            return OK;
        }
        List<String> a = new ArrayList<>();
        a.add("deps");
        a.addAll(moduleDirsForMaven());
        return HSyncMaven.run(a.toArray(new String[0])) == 0 ? OK : FAILURE;
    }

    private String displayPath(Path p) {
        try {
            return p.toAbsolutePath().normalize().startsWith(cwd) ? cwd.relativize(p.toAbsolutePath().normalize()).toString() : p.toString();
        } catch (RuntimeException ex) {
            return p.toString();
        }
    }

    private int doSyncMaven(String mode) throws IOException {
        if (mode.equals("check") && format.equals("json")) {
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"modules\": [");
            boolean firstModule = true;
            boolean allInSync = true;
            for (String d : moduleDirsForMaven()) {
                Path dir = java.nio.file.Paths.get(d);
                List<Path> drift = HSyncMaven.drift(dir);
                if (!drift.isEmpty()) {
                    allInSync = false;
                }
                if (!firstModule) {
                    sb.append(", ");
                }
                firstModule = false;
                sb.append("{\"path\": \"").append(jsonText(displayPath(dir))).append("\", \"inSync\": ").append(drift.isEmpty())
                        .append(", \"drift\": [");
                for (int i = 0; i < drift.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append("\"").append(jsonText(displayPath(drift.get(i)))).append("\"");
                }
                sb.append("]}");
            }
            sb.append("], \"inSync\": ").append(allInSync).append("\n}");
            out.println(sb);
            return allInSync ? OK : DRIFT;
        }
        List<String> a = new ArrayList<>();
        a.add(mode);
        a.addAll(moduleDirsForMaven());
        int code = HSyncMaven.run(a.toArray(new String[0]));
        if (code == 0) {
            return OK;
        }
        return mode.equals("check") ? DRIFT : FAILURE;
    }

    private int doCheck() throws IOException {
        if (contracts) {
            List<String> texts = new ArrayList<>();
            List<Path> files = new ArrayList<>();
            if (positional.isEmpty()) {
                for (Module m : selectModules(false)) {
                    sourcesOf(m.dir, files);
                }
            } else {
                for (String p : positional) {
                    sourcesOf(cwd.resolve(p).normalize(), files);
                }
            }
            for (Path f : files) {
                texts.add(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            }
            if ("json".equals(format)) {
                out.println(HStage01Parser.contractReportJson(texts));
            } else {
                out.print(HStage01Parser.contractReport(texts));
            }
            return OK;
        }
        // the module blocks: the merge refuses conflicts and undefined properties
        boolean json = "json".equals(format);
        boolean ok = true;
        StringBuilder jsonReport = new StringBuilder();
        if (json) {
            jsonReport.append("{\n  \"ok\": ");
        }
        List<String> modulesJson = new ArrayList<>();
        for (String d : moduleDirsForMaven()) {
            Path dir = java.nio.file.Paths.get(d);
            String error = null;
            try {
                HSyncMaven.depsEntries(dir);
            } catch (IllegalStateException ex) {
                error = ex.getMessage();
                ok = false;
            }
            if (json) {
                modulesJson.add("{\"path\": \"" + jsonText(displayPath(dir)) + "\", \"ok\": " + (error == null)
                        + ", \"warnings\": [], \"errors\": [" + (error == null ? "" : "\"" + jsonText(error) + "\"") + "]}");
            } else if (error != null) {
                err.println("hl check: " + error);
            } else if (!quiet) {
                out.println("[hl] check: " + displayPath(dir) + ": no warning");
            }
        }
        if (json) {
            jsonReport.append(ok).append(",\n  \"modules\": [").append(String.join(", ", modulesJson)).append("]\n}");
            out.println(jsonReport);
        } else if (ok && !quiet && moduleDirsForMaven().isEmpty()) {
            out.println("[hl] check: no warning");
        }
        return ok ? OK : FAILURE;
    }

    private static String[] concat(String first, List<String> rest) {
        List<String> l = new ArrayList<>();
        l.add(first);
        l.addAll(rest);
        return l.toArray(new String[0]);
    }

    private static void sourcesOf(Path p, List<Path> into) throws IOException {
        if (Files.isRegularFile(p)) {
            into.add(p);
            return;
        }
        if (!Files.isDirectory(p)) {
            return;
        }
        Files.walkFileTree(p, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes attrs) {
                String n = d.getFileName() == null ? "" : d.getFileName().toString();
                return n.equals("target") || n.startsWith(".") && !d.equals(p) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (file.toString().endsWith(".hl")) {
                    into.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // ------------------------------------------------------------------------------------------------------------ test and publish (Maven)

    private int doTest() throws IOException {
        List<Module> modules = selectModules(true);
        boolean any = false;
        for (Module m : modules) {
            if (!hasSources(m.test())) {
                continue;
            }
            any = true;
            int code = syncOne(m);
            if (code != OK) {
                return code;
            }
            List<String> cmd = new ArrayList<>(Arrays.asList("mvn", "-B", "-f", m.dir.resolve("pom.xml").toString(), "test"));
            if (quiet) {
                cmd.add(1, "-q");
            }
            if (offline) {
                cmd.add(1, "-o");
            }
            if (testFilter != null) {
                cmd.add("-Dtest=" + testFilter);
            }
            if (!quiet) {
                out.println("[hl] testing " + m.name() + " (Maven, JUnit Platform; reports in target/surefire-reports)");
            }
            code = maven(cmd);
            if (code != 0) {
                err.println("hl test: failed in " + m.name());
                return FAILURE;
            }
        }
        if (!any && !quiet) {
            out.println("[hl] no test under src/test/hl");
        }
        return OK;
    }

    private int doPublish() throws IOException {
        List<Module> modules = selectModules(true);
        for (Module m : modules) {
            int code = syncOne(m);
            if (code != OK) {
                return code;
            }
            List<String> cmd = new ArrayList<>(Arrays.asList("mvn", "-B", "-f", m.dir.resolve("pom.xml").toString(), "deploy"));
            if (skipTests) {
                cmd.add("-DskipTests");
            }
            if (sign) {
                cmd.add("-Dgpg.skip=false");
            }
            if (offline) {
                cmd.add(1, "-o");
            }
            if (maven(cmd) != 0) {
                err.println("hl publish: failed in " + m.name() + " (nothing is uploaded when the tests fail)");
                return FAILURE;
            }
        }
        return OK;
    }

    private int syncOne(Module m) {
        try {
            return HSyncMaven.run(new String[]{"sync", m.dir.toString()}) == 0 ? OK : FAILURE;
        } catch (IOException ex) {
            err.println("hl: " + ex.getMessage());
            return FAILURE;
        }
    }

    private int maven(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).inheritIO().start();
            return p.waitFor();
        } catch (IOException ex) {
            err.println("hl: cannot run Maven (" + cmd.get(0) + "): " + ex.getMessage() + ". `hl test` and `hl publish` need `mvn` on the PATH.");
            return 127;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return FAILURE;
        }
    }

    private static boolean hasSources(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        List<Path> files = new ArrayList<>();
        sourcesOf(dir, files);
        return !files.isEmpty();
    }

    // ------------------------------------------------------------------------------------------------------------ the flag-only form

    private int doLegacy() throws IOException {
        err.println("hl: warning: the flag-only form is deprecated, use `hl build|run|clean [target] files...`");
        if (legacyClean && !legacyRun && positional.isEmpty()) {
            return doClean();
        }
        boolean run = legacyRun || !legacyClean;
        return compile(positional, run, null, Collections.<Path>emptyList());
    }

    // ------------------------------------------------------------------------------------------------------------ io helpers

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean isEmptyDir(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            return !ds.iterator().hasNext();
        }
    }
}
