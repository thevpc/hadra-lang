package net.hl.compiler.stages;

import net.hl.compiler.HL;
import net.hl.compiler.parser.HTemplateExpander;
import net.hl.compiler.parser.HConstructRegistry;
import java.util.ArrayList;
import java.util.List;
import net.hl.compiler.core.types.HLJTypes;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JTypes;
import net.thevpc.jeep.log.LogJTextSourceReport;
import net.thevpc.jeep.source.JTextSource;
import net.thevpc.jeep.source.JTextSourceRoot;
import net.thevpc.jeep.util.JStringUtils;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;
import net.hl.compiler.ast.HNBlock;
import net.hl.compiler.core.HTask;
import net.thevpc.nuts.util.NBlankable;

public class HStage01Parser extends AbstractHStage {

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.AST};
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        return options.containsAnyTask(HTask.AST);
    }

    @Override
    public void processProject(HProject project, HOptions options) {
        JTextSourceRoot[] inputs = options.sources();
        int foundCompilationUnits = 0;
        if (inputs.length > 0) {
            if (NBlankable.isBlank(options.getProjectRoot())) {
                if (inputs.length != 1) {
                    // several sources and no `--root`: the project root is the folder they share
                    String common = commonFolder(inputs);
                    if (common == null) {
                        project.log().jerror("X405", null, null, "several sources are not under one folder: pass --root <folder>");
                        return;
                    }
                    options.setProjectRoot(common);
                } else {
                    options.setProjectRoot(inputs[0].getId());
                }
            }
            project.setRootId(options.getProjectRoot());

                List<JTextSource> items = new ArrayList<>();
            for (JTextSourceRoot input : inputs) {
                for (JTextSource inputItem : input.iterate(new LogJTextSourceReport(project.log()))) {
                    items.add(inputItem);
                }
            }
            storeModuleBlocks(items, project);
            items = expandTemplates(items, project, options);
            List<String> allTexts = new ArrayList<>();
            for (JTextSource item : items) {
                allTexts.add(item.text());
            }
            HConstructRegistry.setCurrent(HConstructRegistry.scan(allTexts));
            for (JTextSource inputItem : items) {
                foundCompilationUnits++;
                DefaultJCompilationUnit c;
                try {
                    c = new DefaultJCompilationUnit(inputItem, project.languageContext());
                } catch (net.thevpc.jeep.JParseBudgetException ex) {
                    project.log().jerror("X404", null, null, "{0}: {1}", inputItem.name(), ex.getMessage());
                    continue;
                }
                ((HNBlock.CompilationUnitBlock) c.getAst()).setCompilationUnit(c);
                project.addCompilationUnit(c);
            }
        }
        if (foundCompilationUnits == 0 && project.log().isSuccessful()) {
            project.log().jerror("X403", null, null, "missing units to compile");
        }
        HLJTypes t = (HLJTypes) project.languageContext().types();
        t.setIndexer(project.indexer());
    }

    /**
     * Front-end source preparation shared by the compiler and IDE/LSP model:
     * Standard Dialect v1 rewriting followed by template expansion.
     *
     * @param rawTexts raw source texts
     * @param dialectMappings optional receiver of per-source dialect mappings
     * @return compiler source texts (same order as input)
     */
    public static List<String> preprocessSourceTexts(List<String> rawTexts,
                                                     List<net.hl.compiler.parser.HDialectV1.MappedText> dialectMappings) {
        return preprocessSourceTexts(rawTexts, dialectMappings, false);
    }

    /**
     * @param forceV1 treat every source as Standard Dialect v1 even when no
     *                source itself starts with a module block or dialect
     *                directive (workspace modules mark the dialect in
     *                {@code module.hl}, outside the code source set)
     */
    public static List<String> preprocessSourceTexts(List<String> rawTexts,
                                                     List<net.hl.compiler.parser.HDialectV1.MappedText> dialectMappings,
                                                     boolean forceV1) {
        net.hl.compiler.parser.HDialectV1.clearWarnings();
        // the dialect is decided on the texts as written (`def package` marks a file, the normalised `package` does not)
        boolean v1 = forceV1;
        for (String raw : rawTexts) {
            v1 |= net.hl.compiler.parser.HDialectV1.isV1(raw == null ? "" : raw);
        }
        // the surface spellings of v1 become the ones the passes read; the offset maps are composed at the end
        List<net.hl.compiler.parser.HDialectV1.MappedText> normMaps = new ArrayList<>();
        List<String> normalized = new ArrayList<>();
        for (String raw : rawTexts) {
            net.hl.compiler.parser.HDialectV1.MappedText n = v1 && raw != null ? net.hl.compiler.parser.HDialectV1.normalize(raw, true)
                    : net.hl.compiler.parser.HDialectV1.MappedText.identity(raw);
            normMaps.add(n);
            normalized.add(n.text);
        }
        rawTexts = normalized;
        // `def syntax` forms and packs: before anything else reads the texts; the offset maps of the expansion are composed with the dialect's
        List<net.hl.compiler.parser.HDialectV1.MappedText> syntaxMaps = dialectMappings == null ? null : net.hl.compiler.parser.HSyntaxForms.expandMapped(rawTexts);
        rawTexts = syntaxMaps == null ? net.hl.compiler.parser.HSyntaxForms.expand(rawTexts) : syntaxMaps.stream().map(m -> m.text).collect(java.util.stream.Collectors.toList());
        List<String> texts = new ArrayList<>();
        for (String raw : rawTexts) {
            v1 |= net.hl.compiler.parser.HDialectV1.isV1(raw == null ? "" : raw);
        }
        net.hl.compiler.parser.HDialectV1.setCurrentProjectIsV1(v1);
        net.hl.compiler.parser.HDialectV1.beginProject(rawTexts);
        for (String raw : rawTexts) {
            net.hl.compiler.parser.HDialectV1.MappedText mapped =
                    net.hl.compiler.parser.HDialectV1.rewriteWithMap(raw == null ? "" : raw, v1);
            if (dialectMappings != null) {
                net.hl.compiler.parser.HDialectV1.MappedText chain = syntaxMaps == null ? mapped : mapped.composeWith(syntaxMaps.get(texts.size()));
                dialectMappings.add(chain.composeWith(normMaps.get(texts.size())));
            }
            texts.add(mapped.text);
        }
        // one package header per project, whatever the files declare (same lengths: the dialect maps stay valid)
        net.hl.compiler.parser.HDialectV1.endProject();
        texts = net.hl.compiler.parser.HDialectV1.unifyPackages(texts, dialectMappings);
        return HTemplateExpander.expand(texts);
    }

    /** `hl check --contracts`: the roles and role edges of the project made of these texts */
    public static String contractReport(List<String> rawTexts) {
        List<String> texts = preprocessForReport(rawTexts);
        return net.hl.compiler.parser.HContractChecker.report(texts);
    }

    /** `hl check --contracts --format json`: roles, contracts, classes and role edges as JSON */
    public static String contractReportJson(List<String> rawTexts) {
        List<String> texts = preprocessForReport(rawTexts);
        return net.hl.compiler.parser.HContractChecker.reportJson(texts);
    }

    private static List<String> preprocessForReport(List<String> rawTexts) {
        boolean v1 = false;
        for (String raw : rawTexts) {
            v1 |= net.hl.compiler.parser.HDialectV1.isV1(raw == null ? "" : raw);
        }
        List<String> normalized = new ArrayList<>();
        for (String raw : rawTexts) {
            normalized.add(v1 && raw != null ? net.hl.compiler.parser.HDialectV1.normalize(raw).text : raw);
        }
        rawTexts = normalized;
        net.hl.compiler.parser.HDialectV1.beginProject(rawTexts);
        try {
            List<String> texts = new ArrayList<>();
            for (String raw : rawTexts) {
                texts.add(net.hl.compiler.parser.HDialectV1.rewriteWithMap(raw == null ? "" : raw, v1).text);
            }
            return net.hl.compiler.parser.HDialectV1.unifyPackages(texts);
        } finally {
            net.hl.compiler.parser.HDialectV1.endProject();
        }
    }

    /** module headers are read from the raw source texts before the dialect front end rewrites them; the jar metadata uses them later */
    private static void storeModuleBlocks(List<JTextSource> items, HProject project) {
        List<net.hl.compiler.module.HModuleBlock> blocks = new ArrayList<>();
        List<String> files = new ArrayList<>();
        List<String> rawTexts = new ArrayList<>();
        for (JTextSource item : items) {
            String text = item.text();
            rawTexts.add(text == null ? "" : text);
            net.hl.compiler.module.HModuleBlock b = null;
            try {
                b = net.hl.compiler.module.HModuleBlock.parseHeader(text == null ? "" : text);
            } catch (RuntimeException ex) {
                // the compiler reports the module-block error when it parses the header
            }
            blocks.add(b);
            files.add(item.name());
        }
        project.getUserProperties().put("hl.module.blocks", blocks);
        project.getUserProperties().put("hl.module.files", files);
        project.getUserProperties().put("hl.module.rawTexts", rawTexts);
        java.util.Map<String, String> rawByName = new java.util.LinkedHashMap<>();
        for (int i = 0; i < files.size(); i++) {
            rawByName.put(files.get(i), rawTexts.get(i));
        }
        project.getUserProperties().put("hl.source.rawByName", rawByName);
        java.util.Set<String> privatePackages = new java.util.LinkedHashSet<>();
        java.util.regex.Matcher pm = java.util.regex.Pattern
                .compile("(?m)@private\\s+def\\s+package\\s+([A-Za-z_][\\w.]*)").matcher("");
        for (String text : rawTexts) {
            pm.reset(text == null ? "" : text);
            while (pm.find()) {
                privatePackages.add(pm.group(1));
            }
        }
        project.getUserProperties().put("hl.privatePackages", new ArrayList<>(privatePackages));
    }

    /** templates (`class Vec<T, \\G, int N>`) are expanded on the text, before parsing: see {@link HTemplateExpander} */
    private List<JTextSource> expandTemplates(List<JTextSource> items, HProject project, HOptions options) {
        List<String> rawTexts = new ArrayList<>();
        for (JTextSource item : items) {
            rawTexts.add(item.text());
        }
        String libraryTemplates = loadClasspathTemplates(options);
        if (!libraryTemplates.isEmpty() && !rawTexts.isEmpty()) {
            rawTexts.set(0, rawTexts.get(0) + "\n" + libraryTemplates + "\n");
        }
        List<String> expanded;
        try {
            expanded = preprocessSourceTexts(rawTexts, null);
            for (String warning : net.hl.compiler.parser.HDialectV1.drainWarnings()) {
                String message = warning.startsWith("HL-W-NULL: ") ? warning.substring("HL-W-NULL: ".length()) : warning;
                project.log().jwarn("HL-W-NULL", null, null, message);
            }
        } catch (IllegalStateException ex) {
            project.log().jerror("X410", null, null, ex.getMessage());
            return items;
        }
        List<JTextSource> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            out.add(expanded.get(i).equals(rawTexts.get(i)) ? items.get(i)
                    : net.thevpc.jeep.source.JTextSourceFactory.fromString(expanded.get(i), items.get(i).name()));
        }
        return out;
    }

    /** template definitions packaged in `META-INF/hl/templates/*.hl` of classpath jars/folders (SPEC §8.1.9) */
    private static String loadClasspathTemplates(HOptions options) {
        if (options == null || options.getClassPath() == null) {
            return "";
        }
        java.util.Map<String, String> byName = new java.util.LinkedHashMap<>();
        for (Object raw : options.getClassPath()) {
            if (raw == null) {
                continue;
            }
            java.nio.file.Path entry = java.nio.file.Paths.get(String.valueOf(raw));
            try {
                if (java.nio.file.Files.isDirectory(entry)) {
                    java.nio.file.Path dir = entry.resolve("META-INF/hl/templates");
                    if (java.nio.file.Files.isDirectory(dir)) {
                        List<java.nio.file.Path> files = new ArrayList<>();
                        try (java.nio.file.DirectoryStream<java.nio.file.Path> ds = java.nio.file.Files.newDirectoryStream(dir, "*.hl")) {
                            for (java.nio.file.Path f : ds) {
                                files.add(f);
                            }
                        }
                        files.sort(null);
                        for (java.nio.file.Path f : files) {
                            byName.putIfAbsent(f.getFileName().toString(), new String(java.nio.file.Files.readAllBytes(f), java.nio.charset.StandardCharsets.UTF_8));
                        }
                    }
                } else if (String.valueOf(entry).endsWith(".jar") && java.nio.file.Files.isRegularFile(entry)) {
                    try (java.util.jar.JarFile jf = new java.util.jar.JarFile(entry.toFile())) {
                        List<String> names = new ArrayList<>();
                        java.util.Enumeration<java.util.jar.JarEntry> en = jf.entries();
                        while (en.hasMoreElements()) {
                            String n = en.nextElement().getName();
                            if (n.startsWith("META-INF/hl/templates/") && n.endsWith(".hl")) {
                                names.add(n);
                            }
                        }
                        names.sort(null);
                        for (String n : names) {
                            java.util.jar.JarEntry e = jf.getJarEntry(n);
                            if (e != null) {
                                byte[] bytes;
                                try (java.io.InputStream in = jf.getInputStream(e)) {
                                    bytes = in.readAllBytes();
                                }
                                byName.putIfAbsent(n.substring(n.lastIndexOf('/') + 1), new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
                            }
                        }
                    }
                }
            } catch (java.io.IOException ignored) {
            }
        }
        if (byName.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String text : byName.values()) {
            sb.append(text);
            if (!text.endsWith("\n")) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /** the deepest folder that contains every input (a file input counts by its parent), or null when the inputs are not plain paths */
    private static String commonFolder(JTextSourceRoot[] inputs) {
        java.nio.file.Path common = null;
        for (JTextSourceRoot input : inputs) {
            java.nio.file.Path p;
            try {
                p = java.nio.file.Paths.get(input.getId()).toAbsolutePath().normalize();
            } catch (RuntimeException ex) {
                return null;
            }
            if (!java.nio.file.Files.isDirectory(p)) {
                p = p.getParent();
            }
            if (p == null) {
                return null;
            }
            if (common == null) {
                common = p;
            } else {
                while (common != null && !p.startsWith(common)) {
                    common = common.getParent();
                }
                if (common == null) {
                    return null;
                }
            }
        }
        return common == null ? null : common.toString();
    }
}
