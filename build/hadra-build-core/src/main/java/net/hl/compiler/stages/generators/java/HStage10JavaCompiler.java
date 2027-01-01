package net.hl.compiler.stages.generators.java;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaCompiler.CompilationTask;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import net.hl.compiler.HL;
import net.hl.compiler.core.HTask;
import net.hl.compiler.core.JModuleId;
import net.hl.compiler.stages.AbstractHStage;
import net.hl.compiler.utils.DepIdAndFile;
import net.hl.compiler.utils.HFileUtils;
import net.thevpc.jeep.log.JSourceMessage;
import net.thevpc.jeep.msg.Messages;
import net.thevpc.jeep.source.JTextSource;
import net.thevpc.jeep.source.JTextSourceFactory;
import net.thevpc.jeep.source.JTextSourceToken;
import net.thevpc.nuts.artifact.NDescriptor;
import net.thevpc.nuts.artifact.NId;
import net.thevpc.nuts.core.NConstants;
import net.thevpc.nuts.text.NDescriptorWriter;
import net.thevpc.nuts.runtime.standalone.DefaultNDependencyBuilder;
import net.thevpc.nuts.runtime.standalone.DefaultNDescriptorBuilder;
import net.thevpc.nuts.runtime.standalone.DefaultNEnvConditionBuilder;
import net.thevpc.nuts.util.NBlankable;

public class HStage10JavaCompiler extends AbstractHStage {

    private static final Logger LOG = Logger.getLogger(HStage10JavaCompiler.class.getName());

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.RUN, HTask.COMPILE, HTask.JAVA};
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        if ((options.containsAnyTask(HTask.COMPILE, HTask.RUN))) {
            if (options.containsAllTasks(HTask.JAVA)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The default environment of the module: the `def import` and `def syntax` lines of its module file, in `META-INF/hl/env.hl`. A project that
     * depends on the module with `@auto def deps` gets them (SPEC §13.6 rule 5).
     */
    private static void writeEnvironment(HProject project, File classesFolder) {
        try {
            for (net.thevpc.jeep.JCompilationUnit cu : project.getCompilationUnits()) {
                String name = cu.getSource() == null ? null : cu.getSource().name();
                if (name != null && (name.endsWith("module.hl") || name.endsWith("/module.hl"))) {
                    File file = new File(name);
                    if (file.isFile()) {
                        List<String> lines = net.hl.compiler.parser.HDialectV1.environmentLines(
                                new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                        if (!lines.isEmpty()) {
                            File env = new File(classesFolder, "META-INF/hl/env.hl");
                            env.getParentFile().mkdirs();
                            java.nio.file.Files.write(env.toPath(), (String.join("\n", lines) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException ex) {
            project.log().jwarn("X000", null, null, "cannot write META-INF/hl/env.hl: " + ex);
        }
    }

    /** library template definitions travel with the module jar (SPEC §8.1.9, DECISIONS §8) */
    @SuppressWarnings("unchecked")
    private static void writeTemplateMetadata(HProject project, File classesFolder) {
        Object rawTexts = project.getUserProperties().get("hl.module.rawTexts");
        if (!(rawTexts instanceof List)) {
            return;
        }
        try {
            for (Object raw : (List<Object>) rawTexts) {
                for (String[] decl : net.hl.compiler.parser.HTemplateExpander.templateDeclarations(raw == null ? null : String.valueOf(raw))) {
                    File file = new File(classesFolder, "META-INF/hl/templates/" + decl[0] + ".hl");
                    file.getParentFile().mkdirs();
                    Files.write(file.toPath(), (decl[1] + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        } catch (IOException | RuntimeException ex) {
            project.log().jwarn("X000", null, null, "cannot write template metadata: " + ex);
        }
    }

    /**
     * `META-INF/hl/module.tson` and `target/sbom.json` (HL-MODULES-DESIGN §7): identity, resolved props, merged
     * dependencies and selected versions. Derived from the raw module headers captured before rewriting.
     */
    @SuppressWarnings("unchecked")
    private static void writeModuleMetadata(HProject project, File classesFolder, HOptions options) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        Object rawFiles = project.getUserProperties().get("hl.module.files");
        if (!(rawBlocks instanceof List) || !(rawFiles instanceof List)) {
            return;
        }
        List<net.hl.compiler.module.HModuleBlock> blocks = (List<net.hl.compiler.module.HModuleBlock>) rawBlocks;
        List<String> files = (List<String>) rawFiles;
        net.hl.compiler.module.HModuleBlock.Coordinate identity = null;
        for (net.hl.compiler.module.HModuleBlock b : blocks) {
            if (b != null && b.identity != null) {
                identity = b.identity;
                break;
            }
        }
        if (identity == null) {
            return;
        }
        List<net.hl.compiler.module.HModuleBlock.Merged> deps;
        try {
            deps = net.hl.compiler.module.HModuleBlock.merge(files, blocks);
        } catch (RuntimeException ex) {
            return;// the compiler already reports the conflicting header
        }
        java.util.Map<String, String> props = new java.util.LinkedHashMap<>();
        java.util.List<net.hl.compiler.module.HModuleBlock.Version> versions = new ArrayList<>();
        for (net.hl.compiler.module.HModuleBlock b : blocks) {
            if (b == null) {
                continue;
            }
            for (net.hl.compiler.module.HModuleBlock.PropEntry e : b.propEntries) {
                if (e.defaultOnly && props.containsKey(e.name)) {
                    continue;
                }
                props.put(e.name, e.value);
            }
            versions.addAll(b.versions);
        }
        String id = identity.group + ":" + identity.artifact + "#" + identity.version;
        String cacheKey = compileCacheKey(project, identity, deps, props, files);
        StringBuilder j = new StringBuilder();
        j.append("{\n");
        j.append("  \"identity\": {\"group\": \"").append(json(identity.group)).append("\", \"artifact\": \"")
                .append(json(identity.artifact)).append("\", \"version\": \"").append(json(identity.version)).append("\"},\n");
        j.append("  \"id\": \"").append(json(id)).append("\",\n");
        j.append("  \"cacheKey\": \"").append(json(cacheKey)).append("\",\n");
        j.append("  \"props\": {");
        boolean first = true;
        for (java.util.Map.Entry<String, String> e : props.entrySet()) {
            if (!first) {
                j.append(", ");
            }
            first = false;
            j.append("\"").append(json(e.getKey())).append("\": \"").append(json(e.getValue())).append("\"");
        }
        j.append("},\n");
        j.append("  \"versions\": [");
        first = true;
        for (net.hl.compiler.module.HModuleBlock.Version v : versions) {
            if (!first) {
                j.append(", ");
            }
            first = false;
            j.append("{\"coordinate\": \"").append(json(v.key)).append("\"");
            if (v.value != null) {
                j.append(", \"version\": \"").append(json(v.value)).append("\"");
            }
            j.append("}");
        }
        j.append("],\n");
        j.append("  \"privatePackages\": [");
        Object rawPrivate = project.getUserProperties().get("hl.privatePackages");
        if (rawPrivate instanceof List) {
            List<String> priv = (List<String>) rawPrivate;
            for (int k = 0; k < priv.size(); k++) {
                if (k > 0) {
                    j.append(", ");
                }
                j.append("\"").append(json(priv.get(k))).append("\"");
            }
        }
        j.append("],\n");
        j.append("  \"dependencies\": [");
        first = true;
        for (net.hl.compiler.module.HModuleBlock.Merged m : deps) {
            net.hl.compiler.module.HModuleBlock.Coordinate c = m.dep.coordinate;
            if (!first) {
                j.append(", ");
            }
            first = false;
            j.append("{\"group\": \"").append(json(c.group)).append("\", \"artifact\": \"").append(json(c.artifact)).append("\"");
            if (c.version != null) {
                j.append(", \"version\": \"").append(json(c.version)).append("\"");
            }
            if (c.classifier != null) {
                j.append(", \"classifier\": \"").append(json(c.classifier)).append("\"");
            }
            if (c.packaging != null) {
                j.append(", \"packaging\": \"").append(json(c.packaging)).append("\"");
            }
            j.append(", \"scope\": \"").append(json(m.dep.scope)).append("\"");
            if (m.dep.optional) {
                j.append(", \"optional\": true");
            }
            if (m.dep.auto) {
                j.append(", \"auto\": true");
            }
            if (!m.dep.without.isEmpty()) {
                j.append(", \"exclusions\": [");
                for (int k = 0; k < m.dep.without.size(); k++) {
                    if (k > 0) {
                        j.append(", ");
                    }
                    j.append("\"").append(json(m.dep.without.get(k))).append("\"");
                }
                j.append("]");
            }
            if (m.file != null) {
                j.append(", \"declaredIn\": \"").append(json(m.file)).append("\"");
            }
            j.append("}");
        }
        j.append("]\n}\n");
        try {
            File moduleFile = new File(classesFolder, "META-INF/hl/module.tson");
            moduleFile.getParentFile().mkdirs();
            Files.write(moduleFile.toPath(), j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String targetFolder = options.getTargetFolder();
            if (targetFolder != null && !targetFolder.trim().isEmpty()) {
                java.nio.file.Path sbom = java.nio.file.Paths.get(targetFolder).resolve("sbom.json");
                Files.createDirectories(sbom.getParent());
                StringBuilder x = new StringBuilder();
                x.append("{\n  \"bomFormat\": \"CycloneDX\",\n  \"specVersion\": \"1.5\",\n  \"version\": 1,\n");
                x.append("  \"metadata\": {\"component\": {\"type\": \"library\", \"group\": \"").append(json(identity.group))
                        .append("\", \"name\": \"").append(json(identity.artifact)).append("\", \"version\": \"").append(json(identity.version)).append("\"}},\n");
                x.append("  \"components\": [");
                first = true;
                for (net.hl.compiler.module.HModuleBlock.Merged m : deps) {
                    net.hl.compiler.module.HModuleBlock.Coordinate c = m.dep.coordinate;
                    if (!first) {
                        x.append(", ");
                    }
                    first = false;
                    x.append("{\"type\": \"library\", \"group\": \"").append(json(c.group)).append("\", \"name\": \"").append(json(c.artifact)).append("\"");
                    if (c.version != null) {
                        x.append(", \"version\": \"").append(json(c.version)).append("\"");
                    }
                    if (c.version != null) {
                        x.append(", \"purl\": \"pkg:maven/").append(json(c.group)).append("/").append(json(c.artifact)).append("@").append(json(c.version)).append("\"");
                    }
                    x.append(", \"scope\": \"").append(m.dep.optional ? "optional" : ("test".equals(m.dep.scope) ? "excluded" : "required")).append("\"");
                    String resolvedJar = resolveDependencyJar(options, c);
                    if (resolvedJar != null) {
                        String hash = sha256(resolvedJar);
                        if (hash != null) {
                            x.append(", \"hashes\": [{\"alg\": \"SHA-256\", \"content\": \"").append(hash).append("\"}]");
                        }
                    }
                    String versionSource = c.version == null ? "managed" : versionIsManaged(blocks, c) ? "managed" : "declared";
                    x.append(", \"properties\": [{\"name\": \"hl:scope\", \"value\": \"").append(json(m.dep.scope)).append("\"");
                    if (m.file != null) {
                        x.append("}, {\"name\": \"hl:declaredIn\", \"value\": \"").append(json(m.file)).append("\"");
                    }
                    x.append("}, {\"name\": \"hl:origin\", \"value\": \"").append(resolvedJar != null ? "resolved" : "declared").append("\"");
                    x.append("}, {\"name\": \"hl:versionSource\", \"value\": \"").append(versionSource).append("\"}]}");
                }
                x.append("]\n}\n");
                Files.write(sbom, x.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                java.nio.file.Path lock = java.nio.file.Paths.get(targetFolder).resolve("hl/lock.tson");
                Files.createDirectories(lock.getParent());
                StringBuilder l = new StringBuilder();
                l.append("{\n  \"version\": 1,\n  \"reproducible\": true,\n");
                l.append("  \"module\": \"").append(json(id)).append("\",\n  \"cacheKey\": \"").append(json(cacheKey))
                        .append("\",\n  \"dependencies\": [");
                boolean firstLock = true;
                for (net.hl.compiler.module.HModuleBlock.Merged m : deps) {
                    net.hl.compiler.module.HModuleBlock.Coordinate c = m.dep.coordinate;
                    if (!firstLock) {
                        l.append(", ");
                    }
                    firstLock = false;
                    l.append("{\"coordinate\": \"").append(json(c.group + ":" + c.artifact + (c.version == null ? "" : "#" + c.version)))
                            .append("\", \"scope\": \"").append(json(m.dep.scope))
                            .append("\", \"optional\": ").append(m.dep.optional);
                    String resolvedJar = resolveDependencyJar(options, c);
                    if (resolvedJar != null) {
                        String hash = sha256(resolvedJar);
                        if (hash != null) {
                            l.append(", \"sha256\": \"").append(hash).append("\"");
                        }
                        l.append(", \"file\": \"").append(json(resolvedJar)).append("\"");
                    }
                    if (m.file != null) {
                        l.append(", \"declaredIn\": \"").append(json(m.file)).append("\"");
                    }
                    l.append("}");
                }
                l.append("],\n  \"jars\": [");
                boolean firstJar = true;
                if (options.getClassPath() != null) {
                    java.util.Set<String> seenJars = new java.util.HashSet<>();
                    for (Object rawItem : options.getClassPath()) {
                        String item = rawItem == null ? null : rawItem.toString();
                        if (item == null || !item.endsWith(".jar") || !seenJars.add(item) || !Files.isRegularFile(java.nio.file.Paths.get(item))) {
                            continue;
                        }
                        if (!firstJar) {
                            l.append(", ");
                        }
                        firstJar = false;
                        String hash = sha256(item);
                        l.append("{\"path\": \"").append(json(item)).append("\"");
                        if (hash != null) {
                            l.append(", \"sha256\": \"").append(hash).append("\"");
                        }
                        l.append("}");
                    }
                }
                l.append("]\n}\n");
                Files.write(lock, l.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (IOException ex) {
            project.log().jwarn("X000", null, null, "cannot write module metadata: " + ex);
        }
    }

    /** deterministic compile cache key: identity, merged dependencies, props and raw source/module header contents (SPEC §18) */
    private static String compileCacheKey(HProject project, net.hl.compiler.module.HModuleBlock.Coordinate identity,
                                          List<net.hl.compiler.module.HModuleBlock.Merged> deps,
                                          java.util.Map<String, String> props, List<String> files) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            StringBuilder b = new StringBuilder();
            b.append("hl-cache-v1\n").append(identity.group).append(':').append(identity.artifact).append('#').append(identity.version).append('\n');
            List<net.hl.compiler.module.HModuleBlock.Merged> sortedDeps = new ArrayList<>(deps);
            sortedDeps.sort((a, c) -> a.dep.coordinate.toString().compareTo(c.dep.coordinate.toString()));
            for (net.hl.compiler.module.HModuleBlock.Merged m : sortedDeps) {
                b.append(m.dep.coordinate).append('|').append(m.dep.scope).append('|').append(m.dep.optional).append('|').append(m.dep.auto).append('|');
                List<String> without = new ArrayList<>(m.dep.without);
                without.sort(null);
                b.append(String.join(",", without)).append('\n');
            }
            for (java.util.Map.Entry<String, String> e : new java.util.TreeMap<>(props).entrySet()) {
                b.append("prop:").append(e.getKey()).append('=').append(e.getValue()).append('\n');
            }
            Object rawTexts = project.getUserProperties().get("hl.module.rawTexts");
            if (rawTexts instanceof List) {
                for (int k = 0; k < ((List<?>) rawTexts).size(); k++) {
                    Object raw = ((List<?>) rawTexts).get(k);
                    String name = k < files.size() ? files.get(k) : String.valueOf(k);
                    b.append("source:").append(name).append(':').append(raw == null ? "" : String.valueOf(raw)).append('\n');
                }
            }
            md.update(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] d = md.digest();
            StringBuilder hex = new StringBuilder(d.length * 2);
            for (byte x : d) {
                hex.append(String.format("%02x", x & 0xff));
            }
            return hex.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static String resolveDependencyJar(HOptions<?> options, net.hl.compiler.module.HModuleBlock.Coordinate c) {
        if (options == null || options.getClassPath() == null) {
            return null;
        }
        String prefix = c.artifact + "-";
        for (String item : options.getClassPath()) {
            if (item == null || !item.endsWith(".jar")) {
                continue;
            }
            java.nio.file.Path p = java.nio.file.Paths.get(item);
            String name = p.getFileName() == null ? null : p.getFileName().toString();
            if (name != null && name.startsWith(prefix)
                    && (c.version == null || name.equals(c.artifact + "-" + c.version + ".jar") || name.startsWith(c.artifact + "-" + c.version + "-"))
                    && Files.isRegularFile(p)) {
                return item;
            }
        }
        return null;
    }

    private static boolean versionIsManaged(List<net.hl.compiler.module.HModuleBlock> blocks, net.hl.compiler.module.HModuleBlock.Coordinate c) {
        for (net.hl.compiler.module.HModuleBlock b : blocks) {
            if (b == null) {
                continue;
            }
            for (net.hl.compiler.module.HModuleBlock.Version v : b.versions) {
                if (v.key.equals(c.group + ":" + c.artifact) && java.util.Objects.equals(v.value, c.version)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String sha256(String file) {
        try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(file))) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception ex) {
            return null;
        }
    }

    /** `META-INF/hl/index.tson`: packages, project types and the default environment (`def import`/`def syntax`) */
    @SuppressWarnings("unchecked")
    private static void writeIndexMetadata(HProject project, File classesFolder) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        Object rawFiles = project.getUserProperties().get("hl.module.files");
        Object rawTexts = project.getUserProperties().get("hl.module.rawTexts");
        if (!(rawBlocks instanceof List) || !(rawFiles instanceof List)) {
            return;
        }
        List<net.hl.compiler.module.HModuleBlock> blocks = (List<net.hl.compiler.module.HModuleBlock>) rawBlocks;
        boolean hasIdentity = false;
        for (net.hl.compiler.module.HModuleBlock b : blocks) {
            if (b != null && b.identity != null) {
                hasIdentity = true;
                break;
            }
        }
        if (!hasIdentity) {
            return;
        }
        java.util.Set<String> projectSources = new java.util.HashSet<>();
        for (net.thevpc.jeep.JCompilationUnit cu : project.getCompilationUnits()) {
            if (cu.getSource() != null && cu.getSource().name() != null) {
                projectSources.add(cu.getSource().name());
            }
        }
        if (rawFiles instanceof List) {
            projectSources.addAll((List<String>) rawFiles);
        }
        java.util.List<net.hl.compiler.index.HIndexedClass> types = new ArrayList<>();
        try {
            for (net.hl.compiler.index.HIndexedClass c : project.indexer().searchTypes()) {
                String source = c.getSource();
                if (source != null && (projectSources.contains(source) || projectSources.stream().anyMatch(s -> s != null && (s.equals(source) || s.endsWith("/" + source) || source.endsWith("/" + s))))) {
                    types.add(c);
                }
            }
        } catch (RuntimeException ex) {
            // the index is best-effort metadata; the classes themselves are authoritative
        }
        types.sort(java.util.Comparator.comparing(net.hl.compiler.index.HIndexedClass::getFullName));
        java.util.Map<String, java.util.List<net.hl.compiler.index.HIndexedClass>> byPackage = new java.util.TreeMap<>();
        for (net.hl.compiler.index.HIndexedClass c : types) {
            byPackage.computeIfAbsent(c.getPackageName() == null ? "" : c.getPackageName(), k -> new ArrayList<>()).add(c);
        }
        java.util.List<String> env = new ArrayList<>();
        if (rawTexts instanceof List) {
            for (String text : (List<String>) rawTexts) {
                if (text != null) {
                    try {
                        env.addAll(net.hl.compiler.parser.HDialectV1.environmentLines(text));
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        }
        java.util.List<String> imports = new ArrayList<>();
        java.util.List<String> syntax = new ArrayList<>();
        for (String line : env) {
            String body = line.replaceAll(";\\s*$", "").trim();
            if (body.startsWith("def import ")) {
                String target = body.substring("def import ".length()).trim();
                if (!imports.contains(target)) {
                    imports.add(target);
                }
            } else if (body.startsWith("def syntax ")) {
                String target = body.substring("def syntax ".length()).trim().replace("\"", "");
                if (!syntax.contains(target)) {
                    syntax.add(target);
                }
            }
        }
        java.util.List<net.hl.compiler.index.HIndexedMethod> methods = new ArrayList<>();
        java.util.List<net.hl.compiler.index.HIndexedField> fields = new ArrayList<>();
        try {
            for (net.hl.compiler.index.HIndexedClass c : types) {
                methods.addAll(project.indexer().searchMethods(c.getFullName(), null, false));
                fields.addAll(project.indexer().searchFields(c.getFullName(), null, false));
            }
            methods.sort(java.util.Comparator.comparing(net.hl.compiler.index.HIndexedMethod::getId));
            fields.sort(java.util.Comparator.comparing(net.hl.compiler.index.HIndexedField::getId));
        } catch (RuntimeException ex) {
            // best-effort index metadata
        }
        StringBuilder j = new StringBuilder();
        j.append("{\n  \"packages\": [");
        boolean firstPkg = true;
        for (java.util.Map.Entry<String, java.util.List<net.hl.compiler.index.HIndexedClass>> e : byPackage.entrySet()) {
            if (!firstPkg) {
                j.append(", ");
            }
            firstPkg = false;
            j.append("{\"name\": \"").append(json(e.getKey())).append("\", \"types\": [");
            boolean firstType = true;
            for (net.hl.compiler.index.HIndexedClass c : e.getValue()) {
                if (!firstType) {
                    j.append(", ");
                }
                firstType = false;
                j.append("\"").append(json(c.getFullName())).append("\"");
            }
            j.append("]}");
        }
        j.append("],\n  \"types\": [");
        boolean firstType = true;
        for (net.hl.compiler.index.HIndexedClass c : types) {
            if (!firstType) {
                j.append(", ");
            }
            firstType = false;
            j.append("{\"name\": \"").append(json(c.getFullName())).append("\", \"simpleName\": \"").append(json(c.getSimpleName()))
                    .append("\", \"package\": \"").append(json(c.getPackageName() == null ? "" : c.getPackageName()))
                    .append("\", \"kind\": \"").append(json(typeKind(c))).append("\"");
            if (c.getSource() != null) {
                j.append(", \"source\": \"").append(json(c.getSource())).append("\"");
            }
            appendStringArray(j, "superTypes", c.getSuperTypes());
            appendStringArray(j, "annotations", annotationNames(c.getAnnotations()).toArray(new String[0]));
            appendStringArray(j, "imports", c.getImports());
            j.append("}");
        }
        j.append("],\n  \"imports\": [");
        for (int i = 0; i < imports.size(); i++) {
            if (i > 0) {
                j.append(", ");
            }
            j.append("\"").append(json(imports.get(i))).append("\"");
        }
        j.append("],\n  \"syntax\": [");
        for (int i = 0; i < syntax.size(); i++) {
            if (i > 0) {
                j.append(", ");
            }
            j.append("\"").append(json(syntax.get(i))).append("\"");
        }
        j.append("],\n  \"declarations\": [");
        boolean firstDecl = true;
        for (net.hl.compiler.index.HIndexedMethod m : methods) {
            if (!firstDecl) {
                j.append(", ");
            }
            firstDecl = false;
            j.append("{\"kind\": \"method\", \"owner\": \"").append(json(m.getDeclaringType()))
                    .append("\", \"name\": \"").append(json(m.getName()))
                    .append("\", \"signature\": \"").append(json(m.getSignature() == null ? m.getName() : m.getSignature().toString()))
                    .append("\", \"returnType\": \"").append(json(m.getReturnType())).append("\"");
            appendStringArray(j, "annotations", annotationNames(m.getAnnotations()).toArray(new String[0]));
            j.append("}");
        }
        for (net.hl.compiler.index.HIndexedField f : fields) {
            if (!firstDecl) {
                j.append(", ");
            }
            firstDecl = false;
            j.append("{\"kind\": \"field\", \"owner\": \"").append(json(f.getDeclaringType()))
                    .append("\", \"name\": \"").append(json(f.getName()))
                    .append("\", \"type\": \"").append(json(f.getType())).append("\"");
            appendStringArray(j, "annotations", annotationNames(f.getAnnotations()).toArray(new String[0]));
            j.append("}");
        }
        j.append("],\n  \"privatePackages\": [");
        Object rawPrivate = project.getUserProperties().get("hl.privatePackages");
        if (rawPrivate instanceof List) {
            List<String> priv = (List<String>) rawPrivate;
            for (int k = 0; k < priv.size(); k++) {
                if (k > 0) {
                    j.append(", ");
                }
                j.append("\"").append(json(priv.get(k))).append("\"");
            }
        }
        j.append("],\n  \"environment\": [");
        for (int i = 0; i < env.size(); i++) {
            if (i > 0) {
                j.append(", ");
            }
            j.append("\"").append(json(env.get(i))).append("\"");
        }
        j.append("]\n}\n");
        try {
            File file = new File(classesFolder, "META-INF/hl/index.tson");
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ex) {
            project.log().jwarn("X000", null, null, "cannot write META-INF/hl/index.tson: " + ex);
        }
    }

    private static java.util.List<String> annotationNames(net.hl.compiler.index.AnnInfo[] annotations) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (annotations != null) {
            for (net.hl.compiler.index.AnnInfo a : annotations) {
                if (a != null && a.getName() != null && !out.contains(a.getName())) {
                    out.add(a.getName());
                }
            }
        }
        return out;
    }

    private static void appendStringArray(StringBuilder j, String key, String[] values) {
        j.append(", \"").append(key).append("\": [");
        if (values != null) {
            for (int i = 0; i < values.length; i++) {
                if (i > 0) {
                    j.append(", ");
                }
                j.append("\"").append(json(values[i] == null ? "" : values[i])).append("\"");
            }
        }
        j.append("]");
    }

    private static String typeKind(net.hl.compiler.index.HIndexedClass c) {
        for (net.hl.compiler.index.AnnInfo a : c.getAnnotations()) {
            String n = a.getName();
            if (n == null) {
                continue;
            }
            int dot = n.lastIndexOf('.');
            String s = dot >= 0 ? n.substring(dot + 1) : n;
            if (s.equals("interface") || s.equals("enum") || s.equals("annotation")) {
                return s;
            }
            if (s.equals("value") || s.equals("record") || s.equals("data")) {
                return s;
            }
        }
        return "class";
    }

    private static String json(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.toString();
    }

    @Override
    public void processProject(HProject project, HOptions options) {
        HJavaContextHelper jn = HJavaContextHelper.of(project);
        File classesFolder = HFileUtils.getPath(
                HFileUtils.coalesce(options.getClassFolder(), "hl/classes"),
                Paths.get(HFileUtils.coalesce(options.getTargetFolder(), "target"))
        ).toFile();
        File jarFolder = HFileUtils.getPath(
                HFileUtils.coalesce(options.getJarFolder(), "hl"),
                Paths.get(HFileUtils.coalesce(options.getTargetFolder(), "target"))
        ).toFile();
               
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<JavaFileObject> compilationUnits = new ArrayList<>();
        for (String javaFile : jn.getJavaFiles()) {
            compilationUnits.add(new SimpleJavaFileObjectImpl(new File(javaFile).toURI(), JavaFileObject.Kind.SOURCE));
        }
        String jpmsModuleName = null;
        String jpmsSource = null;
        if (isModulePropEnabled(project, "hl.jpms")) {
            jpmsModuleName = automaticModuleName(project);
            if (jpmsModuleName == null) {
                JModuleId mid = JModuleId.valueOf(project.getIndexedProject().getModuleId());
                String raw = (mid.getGroupId() == null || mid.getGroupId().isEmpty() ? "" : mid.getGroupId() + ".") + mid.getArtifactId();
                jpmsModuleName = raw.replaceAll("[^A-Za-z0-9_.]", "_");
            }
            java.util.Set<String> privatePackages = new java.util.HashSet<>();
            Object rawPrivate = project.getUserProperties().get("hl.privatePackages");
            if (rawPrivate instanceof List) {
                for (Object o : (List<?>) rawPrivate) {
                    if (o != null) {
                        privatePackages.add(String.valueOf(o));
                    }
                }
            }
            java.util.Set<String> exportPackages = new java.util.TreeSet<>();
            for (String javaFile : jn.getJavaFiles()) {
                try {
                    for (String line : Files.readAllLines(Paths.get(javaFile), java.nio.charset.StandardCharsets.UTF_8)) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("package ") && trimmed.endsWith(";")) {
                            String pkg = trimmed.substring("package ".length(), trimmed.length() - 1).trim();
                            if (!pkg.isEmpty() && !privatePackages.contains(pkg)) {
                                exportPackages.add(pkg);
                            }
                            break;
                        }
                    }
                } catch (IOException ignored) {
                }
            }
            StringBuilder ms = new StringBuilder();
            ms.append("module ").append(jpmsModuleName).append(" {\n");
            for (String pkg : exportPackages) {
                ms.append("  exports ").append(pkg).append(";\n");
            }
            ms.append("}\n");
            jpmsSource = ms.toString();
            final String moduleText = jpmsSource;
            compilationUnits.add(new SimpleJavaFileObject(URI.create("string:///module-info.java"), JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return moduleText;
                }
            });
        }
        classesFolder.mkdirs();
        DepIdAndFile[] dependencyFiles = project.getIndexedProject().getDependencies();
        List<String> joptions = new ArrayList<>();
        joptions.add("-classpath");
        List<String> cpItems = new ArrayList<>(Arrays.stream(dependencyFiles).map(x -> x.getFile()).collect(Collectors.toList()));
        cpItems.addAll(options.getClassPath());// the output of the modules this one depends on
        joptions.add(String.join(File.pathSeparator, cpItems));
        joptions.add("-d");
        joptions.add(classesFolder.getPath());
        if (jpmsModuleName != null) {
            joptions.add("--add-reads");
            joptions.add(jpmsModuleName + "=ALL-UNNAMED");
        }
        String javaRelease = moduleProp(project, "java.release");
        if (javaRelease == null) {
            javaRelease = moduleProp(project, "maven.compiler.release");
        }
        if (javaRelease != null && javaRelease.matches("[0-9]+(\\.[0-9]+)?")) {
            joptions.add("--release");
            joptions.add(javaRelease);
        }

        JModuleId m = JModuleId.valueOf(project.getIndexedProject().getModuleId());
        String jarName = (NBlankable.isBlank(m.getGroupId()) ? "" : (m.getGroupId() + "-"))
                + m.getArtifactId() + "-" + m.getVersion() + ".jar";
        CompilationTask task = compiler.getTask(null, null, diagnostics, joptions, null, compilationUnits);
        boolean success = task.call();
        for (Diagnostic diagnostic : diagnostics.getDiagnostics()) {
            Level level = Level.SEVERE;
            switch (diagnostic.getKind()) {
                case ERROR: {
                    level = Level.SEVERE;
                    break;
                }
                case WARNING: {
                    level = Level.WARNING;
                    break;
                }
                case NOTE: {
                    level = Level.INFO;
                    break;
                }
                case MANDATORY_WARNING: {
                    level = Level.WARNING;
                    break;
                }
                case OTHER: {
                    level = Level.FINE;
                    break;
                }
            }
            project.log().add(
                    new JSourceMessage(
                            diagnostic.getCode(),
                            "javac",
                            new DiagnosticJTextSourceToken(diagnostic),
                            Messages.text(level, diagnostic.getMessage(null))
                    )
            );
        }

        if (success) {
            //need to generate descriptor that contains dependencies...
            //project.getIndexedProject().getDependencies()
            NDescriptor desc = new DefaultNDescriptorBuilder()
                    .id(project.getIndexedProject().getModuleId())
                    .packaging("jar")
                    .condition(
                            new DefaultNEnvConditionBuilder()
                                    .platform(Arrays.asList("java"))
                    )
                    .addDependencies(
                            Arrays.stream(project.getIndexedProject().getDependencies())
                                    .map(
                                            i
                                            -> new DefaultNDependencyBuilder()
                                                    .id(
                                                            NId.of(i.getId())
                                                    ).build()
                                    ).collect(Collectors.toList())
                    ).build();
            NDescriptorWriter.of()
                    .print(desc, new File(classesFolder, "META-INF/" + NConstants.Files.DESCRIPTOR_FILE_NAME));
            writeEnvironment(project, classesFolder);
            writeTemplateMetadata(project, classesFolder);
            writeModuleMetadata(project, classesFolder, options);
            writeIndexMetadata(project, classesFolder);
            jarFolder.mkdirs();
            File jarPath = new File(jarFolder, jarName);
            generateJar(project, jarPath, classesFolder);
            jn.setOutputJarFile(jarPath);
        }
    }

    private void generateJar(HProject project, File jarFile, File... classesAndResourcesFolders) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        String automaticModuleName = automaticModuleName(project);
        if (automaticModuleName != null) {
            manifest.getMainAttributes().putValue("Automatic-Module-Name", automaticModuleName);
        }
        if (classesAndResourcesFolders.length > 0 && classesAndResourcesFolders[0].isDirectory()) {
            String mainClass = findMainClass(classesAndResourcesFolders[0]);
            if (mainClass != null) {
                manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, mainClass);
            }
        }
        try {
            ByteArrayOutputStream manifestBytes = new ByteArrayOutputStream();
            manifest.write(manifestBytes);
            try (JarOutputStream target = new JarOutputStream(new FileOutputStream(jarFile))) {
                JarEntry manifestEntry = new JarEntry("META-INF/MANIFEST.MF");
                manifestEntry.setTime(0L);
                target.putNextEntry(manifestEntry);
                target.write(manifestBytes.toByteArray());
                target.closeEntry();
                for (File classesAndResourcesFolder : classesAndResourcesFolders) {
                    if (classesAndResourcesFolder.isDirectory()) {
                        addToJar(classesAndResourcesFolder, classesAndResourcesFolder, target);
                    } else {
                        addToJar(classesAndResourcesFolder.getParentFile(), classesAndResourcesFolder, target);
                    }
                }
                if (isSelfContained(project)) {
                    addRuntimeToJar(target);
                }
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static String moduleProp(HProject project, String prop) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        if (!(rawBlocks instanceof List)) {
            return null;
        }
        String found = null;
        for (net.hl.compiler.module.HModuleBlock b : (List<net.hl.compiler.module.HModuleBlock>) rawBlocks) {
            if (b != null && b.props.containsKey(prop)) {
                found = b.props.get(prop);
            }
        }
        return found;
    }

    @SuppressWarnings("unchecked")
    private static boolean isModulePropEnabled(HProject project, String prop) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        if (!(rawBlocks instanceof List)) {
            return false;
        }
        for (net.hl.compiler.module.HModuleBlock b : (List<net.hl.compiler.module.HModuleBlock>) rawBlocks) {
            if (b != null && b.props.containsKey(prop)) {
                String v = b.props.get(prop);
                return v != null && (v.equals("true") || v.equals("yes") || v.isEmpty());
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static boolean isSelfContained(HProject project) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        if (!(rawBlocks instanceof List)) {
            return false;
        }
        for (net.hl.compiler.module.HModuleBlock b : (List<net.hl.compiler.module.HModuleBlock>) rawBlocks) {
            if (b != null && b.props.containsKey("hl.selfContained")) {
                String v = b.props.get("hl.selfContained");
                return v != null && (v.equals("true") || v.isEmpty() || v.equals("yes"));
            }
        }
        return false;
    }

    /** include the `net.hl.lang` runtime classes so `java -jar` works without a separate runtime jar */
    private static void addRuntimeToJar(JarOutputStream target) throws IOException {
        java.net.URL location = net.hl.lang.HDefaults.class.getProtectionDomain().getCodeSource() == null ? null
                : net.hl.lang.HDefaults.class.getProtectionDomain().getCodeSource().getLocation();
        if (location == null) {
            return;
        }
        File source;
        try {
            source = new File(location.toURI());
        } catch (Exception ex) {
            return;
        }
        if (source.isDirectory()) {
            File runtimeRoot = source;
            if (!new File(runtimeRoot, "net/hl/lang/HDefaults.class").isFile()) {
                return;
            }
            addRuntimeDirectory(runtimeRoot, runtimeRoot, target);
        } else if (source.isFile()) {
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(source)) {
                List<java.util.jar.JarEntry> entries = new java.util.ArrayList<>();
                java.util.Enumeration<java.util.jar.JarEntry> en = jf.entries();
                while (en.hasMoreElements()) {
                    java.util.jar.JarEntry e = en.nextElement();
                    if (e.getName().startsWith("net/hl/lang/") && !e.isDirectory() && !e.getName().startsWith("META-INF/")) {
                        entries.add(e);
                    }
                }
                entries.sort(java.util.Comparator.comparing(java.util.jar.JarEntry::getName));
                for (java.util.jar.JarEntry e : entries) {
                    java.util.jar.JarEntry copy = new java.util.jar.JarEntry(e.getName());
                    copy.setTime(0L);
                    target.putNextEntry(copy);
                    try (java.io.InputStream in = jf.getInputStream(e)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            target.write(buf, 0, n);
                        }
                    }
                    target.closeEntry();
                }
            }
        }
    }

    private static void addRuntimeDirectory(File root, File source, JarOutputStream target) throws IOException {
        File[] children = source.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children, java.util.Comparator.comparing(File::getName));
        for (File child : children) {
            if (child.isDirectory()) {
                addRuntimeDirectory(root, child, target);
            } else if (!child.getName().equals("MANIFEST.MF")) {
                String rel = root.toPath().relativize(child.toPath()).toString().replace(File.separatorChar, '/');
                JarEntry entry = new JarEntry(rel);
                entry.setTime(0L);
                target.putNextEntry(entry);
                try (java.io.InputStream in = new java.io.FileInputStream(child)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        target.write(buf, 0, n);
                    }
                }
                target.closeEntry();
            }
        }
    }

    /** the default JPMS name derived from the module coordinates (`com.example:my-lib` -> `com.example.my_lib`) */
    @SuppressWarnings("unchecked")
    private static String automaticModuleName(HProject project) {
        Object rawBlocks = project.getUserProperties().get("hl.module.blocks");
        if (!(rawBlocks instanceof List)) {
            return null;
        }
        for (net.hl.compiler.module.HModuleBlock b : (List<net.hl.compiler.module.HModuleBlock>) rawBlocks) {
            if (b == null || b.identity == null || b.identity.artifact == null) {
                continue;
            }
            String group = b.identity.group == null ? "" : b.identity.group.trim();
            String artifact = b.identity.artifact.trim();
            String raw = group.isEmpty() ? artifact : group + "." + artifact;
            String[] parts = raw.split("\\.");
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                String clean = part.replaceAll("[^A-Za-z0-9_]", "_");
                if (clean.isEmpty()) {
                    continue;
                }
                if (Character.isDigit(clean.charAt(0))) {
                    clean = "_" + clean;
                }
                if (out.length() > 0) {
                    out.append('.');
                }
                out.append(clean);
            }
            if (out.length() > 0) {
                return out.toString();
            }
        }
        return null;
    }

    /** the single class carrying `public static void main(String[])`, or null when there is none or several */
    private static String findMainClass(File classesFolder) {
        List<String> mains = new ArrayList<>();
        java.nio.file.Path root = classesFolder.toPath();
        try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(root)) {
            files.filter(p -> p.toString().endsWith(".class") && !p.getFileName().toString().contains("$"))
                    .forEach(p -> {
                        String rel = root.relativize(p).toString().replace(File.separatorChar, '.');
                        rel = rel.substring(0, rel.length() - ".class".length());
                        try (java.io.DataInputStream in = new java.io.DataInputStream(new BufferedInputStream(new FileInputStream(p.toFile())))) {
                            if (HStage11JavaRun.hasMainMethod(in)) {
                                mains.add(rel);
                            }
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ex) {
            return null;
        }
        return mains.size() == 1 ? mains.get(0) : null;
    }

    private void addToJar(File sourceRoot, File source, JarOutputStream target) throws IOException {
        BufferedInputStream in = null;
        try {
            String rootPath = sourceRoot.getPath().replace("\\", "/");
            String sourcePath = source.getPath().replace("\\", "/");
            sourcePath = sourcePath.substring(rootPath.length());
            if (source.isDirectory()) {
                String name = sourcePath;
                if (!name.isEmpty()) {
                    if (!name.endsWith("/")) {
                        name += "/";
                    }
                    if (!name.equals("/") && name.startsWith("/")) {
                        name = name.substring(1);
                    }
                    JarEntry entry = new JarEntry(name);
                    entry.setTime(0L);
                    target.putNextEntry(entry);
                    target.closeEntry();
                }
                File[] nested = source.listFiles();
                if (nested != null) {
                    Arrays.sort(nested, java.util.Comparator.comparing(File::getName));
                    for (File nestedFile : nested) {
                        addToJar(sourceRoot, nestedFile, target);
                    }
                }
                return;
            }

            String name = sourcePath;
            if (!name.equals("/") && name.startsWith("/")) {
                name = name.substring(1);
            }
            JarEntry entry = new JarEntry(name);
            entry.setTime(0L);
            target.putNextEntry(entry);
            in = new BufferedInputStream(new FileInputStream(source));

            byte[] buffer = new byte[1024];
            while (true) {
                int count = in.read(buffer);
                if (count == -1) {
                    break;
                }
                target.write(buffer, 0, count);
            }
            target.closeEntry();
        } finally {
            if (in != null) {
                in.close();
            }
        }
    }

    static class DiagnosticJTextSourceToken implements JTextSourceToken {

        private final Diagnostic diagnostic;

        public DiagnosticJTextSourceToken(Diagnostic diagnostic) {
            this.diagnostic = diagnostic;
        }

        @Override
        public JTextSource getSource() {
            final Object s = diagnostic.getSource();
            if (s instanceof JavaFileObject) {
                final URI u = ((JavaFileObject) s).toUri();
                return JTextSourceFactory.fromURI(u);
            }
            return null;//String.valueOf();
        }

        @Override
        public int getStartLineNumber() {
            return (int) diagnostic.getLineNumber();
        }

        @Override
        public int getStartColumnNumber() {
            return (int) diagnostic.getColumnNumber();
        }

        @Override
        public int getStartCharacterNumber() {
            return (int) diagnostic.getStartPosition();
        }

        @Override
        public int getEndLineNumber() {
            return (int) diagnostic.getLineNumber();
        }

        @Override
        public int getEndColumnNumber() {
            return (int) diagnostic.getColumnNumber();
        }

        @Override
        public int getEndCharacterNumber() {
            return (int) diagnostic.getEndPosition();
        }

        @Override
        public JTextSourceToken copy() {
            return new DiagnosticJTextSourceToken(diagnostic);
        }

        @Override
        public long getTokenNumber() {
            return -1;
        }
    }

    private class SimpleJavaFileObjectImpl extends SimpleJavaFileObject {

        public SimpleJavaFileObjectImpl(URI uri, Kind kind) {
            super(uri, kind);
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) throws IOException {
            return new String(Files.readAllBytes(Paths.get(toUri())));
        }
    }

}
