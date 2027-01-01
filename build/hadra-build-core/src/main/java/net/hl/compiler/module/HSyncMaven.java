package net.hl.compiler.module;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * `hl sync-maven` / `hl check-maven` for the modules found under a directory (HL-CLI.md, HL-MODULES-DESIGN.md §8): the `.hl` file that carries the
 * module block with coordinates gets a `pom.xml` beside it; `check` reports the poms that differ from what the modules say (drift) or are missing.
 * <pre>java -cp hadra-build-tool.jar net.hl.compiler.module.HSyncMaven sync|check dir…</pre>
 */
public final class HSyncMaven {
    private HSyncMaven() {
    }

    public static final class Module {
        public final Path source;
        public final Path pom;
        public final HModuleBlock block;

        Module(Path source, HModuleBlock block) {
            this.source = source;
            this.pom = source.resolveSibling("pom.xml");
            this.block = block;
        }

        public String expected() {
            return HModulePom.generate(block, source.getFileName().toString());
        }
    }

    public static List<Module> find(Path dir) throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir)) {
            files = s.filter(p -> p.toString().endsWith(".hl")).sorted().collect(Collectors.toList());
        }
        List<Module> out = new ArrayList<>();
        for (Path f : files) {
            HModuleBlock b = HModuleBlock.parseHeader(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            if (b != null && b.identity != null) {
                out.add(new Module(f, b));
            }
        }
        return out;
    }

    /** writes the poms; returns how many files were written */
    public static int sync(Path dir) throws IOException {
        int n = 0;
        for (Module m : find(dir)) {
            String xml = m.expected();
            if (!Files.exists(m.pom) || !new String(Files.readAllBytes(m.pom), StandardCharsets.UTF_8).equals(xml)) {
                Files.write(m.pom, xml.getBytes(StandardCharsets.UTF_8));
                n++;
            }
        }
        return n;
    }

    /** the poms that are missing or differ from the modules */
    public static List<Path> drift(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        for (Module m : find(dir)) {
            if (!Files.exists(m.pom) || !new String(Files.readAllBytes(m.pom), StandardCharsets.UTF_8).equals(m.expected())) {
                out.add(m.pom);
            }
        }
        return out;
    }

    /** the merged dependency entries of the `.hl` files directly in {@code dir} (one module = one directory tree of one project) */
    public static List<HModuleBlock.Merged> depsEntries(Path dir) throws IOException {
        List<String> files = new ArrayList<>();
        List<HModuleBlock> blocks = new ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.walk(dir)) {
            List<Path> all = new ArrayList<>();
            // a directory with a `module.hl` of its own below this one is another module: not ours
            List<Path> childModules = new ArrayList<>();
            try (java.util.stream.Stream<Path> m = Files.walk(dir)) {
                m.filter(f -> f.getFileName().toString().equals("module.hl") && !f.getParent().equals(dir)).forEach(f -> childModules.add(f.getParent()));
            }
            s.filter(f -> f.toString().endsWith(".hl") && childModules.stream().noneMatch(f::startsWith)).sorted().forEach(all::add);
            for (Path f : all) {
                String text = new String(Files.readAllBytes(f), java.nio.charset.StandardCharsets.UTF_8);
                HModuleBlock b = HModuleBlock.parseHeader(text);
                if (b != null) {
                    files.add(dir.relativize(f).toString());
                    blocks.add(b);
                }
            }
        }
        try {
            return HModuleBlock.merge(files, blocks);
        } catch (IllegalStateException e) {
            throw new IllegalStateException(e.getMessage());
        }
    }

    /** the merged dependencies of the `.hl` files directly in {@code dir} (one module = one directory tree of one project), one line per entry */
    public static String deps(Path dir) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (HModuleBlock.Merged m : depsEntries(dir)) {
            sb.append(String.format("%-60s %-9s %s%n", m.dep.coordinate, m.dep.scope + (m.dep.optional ? "?" : ""), m.file));
        }
        return sb.toString();
    }

    public static void main(String[] args) throws IOException {
        int code = run(args);
        if (code != 0) {
            System.exit(code);
        }
    }

    /** `sync|check|deps <dir>...`: the process exit code (0 ok, 1 drift or conflict, 2 usage) */
    public static int run(String[] args) throws IOException {
        if (args.length < 2 || !(args[0].equals("sync") || args[0].equals("check") || args[0].equals("deps"))) {
            System.err.println("usage: HSyncMaven sync|check|deps <dir>...");
            return 2;
        }
        if (args[0].equals("deps")) {
            // `hl deps`: the merged dependency list of each module directory, with the file each entry comes from
            for (int i = 1; i < args.length; i++) {
                try {
                    System.out.print(deps(Paths.get(args[i])));
                } catch (IllegalStateException e) {
                    System.err.println(e.getMessage());
                    return 1;
                }
            }
            return 0;
        }
        int bad = 0;
        for (int i = 1; i < args.length; i++) {
            if (args[0].equals("sync")) {
                System.out.println(args[i] + ": " + sync(Paths.get(args[i])) + " pom(s) written");
            } else {
                List<Path> d = drift(Paths.get(args[i]));
                for (Path p : d) {
                    System.out.println("drift: " + p);
                }
                bad += d.size();
            }
        }
        return bad > 0 ? 1 : 0;
    }
}
