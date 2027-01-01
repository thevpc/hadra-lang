package net.thevpc.hl.test;

import net.hl.compiler.cli.HLCli;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** the `hl` command line (doc/spec/HL-CLI.md): what each command does in a folder, and its exit code */
public class TestHLCli {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static final class Out {
        int code;
        String out;
        String err;
    }

    private static Out hl(Path cwd, String... args) throws Exception {
        PrintStream oldOut = System.out;
        ByteArrayOutputStream so = new ByteArrayOutputStream();
        ByteArrayOutputStream se = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(so, true, "UTF-8");
        PrintStream err = new PrintStream(se, true, "UTF-8");
        System.setOut(out);// the program of `hl run` writes to the JVM's stdout
        Out r = new Out();
        try {
            r.code = HLCli.run(args, cwd, out, err);
        } finally {
            System.setOut(oldOut);
        }
        r.out = new String(so.toByteArray(), StandardCharsets.UTF_8);
        r.err = new String(se.toByteArray(), StandardCharsets.UTF_8);
        return r;
    }

    @Test
    public void newCreatesAModule() throws Exception {
        Path dir = Files.createTempDirectory("hl-new");
        Out r = hl(dir, "new", "com.example:hello-lib#2.0");
        Assertions.assertEquals(0, r.code, r.err);
        Path m = dir.resolve("hello-lib");
        Assertions.assertTrue(Files.readString(m.resolve("module.hl")).contains("def module \"com.example:hello-lib#2.0\""));
        Path main = m.resolve("src/main/hl/com/example/hello_lib/Main.hl");
        Assertions.assertTrue(Files.readString(main).startsWith("def package com.example.hello_lib;"));
        Assertions.assertTrue(Files.isDirectory(m.resolve("src/test/hl")));
        Assertions.assertFalse(Files.exists(m.resolve("pom.xml")), "no pom is written");
    }

    @Test
    public void newSingleFileAndWorkspace() throws Exception {
        Path dir = Files.createTempDirectory("hl-new2");
        Assertions.assertEquals(0, hl(dir, "new", "g:one", "--single-file").code);
        Assertions.assertTrue(Files.readString(dir.resolve("one.hl")).startsWith("def module \"g:one#1.0\""));
        Assertions.assertEquals(0, hl(dir, "new", "g:ws#3", "--workspace").code);
        Assertions.assertTrue(Files.readString(dir.resolve("ws/module.hl")).contains("modules { \"app\" }"));
        Assertions.assertTrue(Files.readString(dir.resolve("ws/app/module.hl")).contains("\"g:app#3\""));
    }

    @Test
    public void newNeverOverwrites() throws Exception {
        Path dir = Files.createTempDirectory("hl-new3");
        Assertions.assertEquals(0, hl(dir, "new", "g:a#1").code);
        Out again = hl(dir, "new", "g:a#1");
        Assertions.assertEquals(1, again.code);
        Assertions.assertTrue(again.err.contains("not empty"), again.err);
        Assertions.assertEquals(2, hl(dir, "new").code, "the coordinates are required");
        Assertions.assertEquals(2, hl(dir, "new", "nope").code, "bad coordinates are a usage error");
    }

    @Test
    public void aNewModuleBuildsRunsAndCleans() throws Exception {
        Path dir = Files.createTempDirectory("hl-run");
        Assertions.assertEquals(0, hl(dir, "new", "com.example:hello#1.0").code);
        Path m = dir.resolve("hello");
        Out build = hl(m, "build");
        Assertions.assertEquals(0, build.code, build.err);
        Assertions.assertTrue(Files.isDirectory(m.resolve("target")), "the build output is in target/");
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(m.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar, "the module jar");
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.jar.JarEntry meta = jf.getJarEntry("META-INF/hl/module.tson");
            Assertions.assertNotNull(meta, "META-INF/hl/module.tson is in the jar");
            String json = new String(jf.getInputStream(meta).readAllBytes(), StandardCharsets.UTF_8);
            Assertions.assertTrue(json.contains("\"artifact\": \"hello\""), json);
            Assertions.assertTrue(json.contains("com.example:hello#1.0"), json);
            java.util.jar.JarEntry index = jf.getJarEntry("META-INF/hl/index.tson");
            Assertions.assertNotNull(index, "META-INF/hl/index.tson is in the jar");
            String indexJson = new String(jf.getInputStream(index).readAllBytes(), StandardCharsets.UTF_8);
            Assertions.assertTrue(indexJson.contains("\"packages\""), indexJson);
            Assertions.assertTrue(indexJson.contains("\"types\""), indexJson);
            java.util.jar.Manifest manifest = jf.getManifest();
            String mainClass = manifest == null ? null : manifest.getMainAttributes().getValue("Main-Class");
            Assertions.assertNotNull(mainClass, "the jar manifest names its Main-Class");
            Assertions.assertNotNull(jf.getJarEntry(mainClass.replace('.', '/') + ".class"), mainClass);
            Assertions.assertEquals("com.example.hello",
                    manifest.getMainAttributes().getValue("Automatic-Module-Name"), "the default JPMS name comes from the coordinates");
        }
        Path sbom = m.resolve("target/sbom.json");
        Assertions.assertTrue(Files.isRegularFile(sbom), "target/sbom.json");
        String bom = Files.readString(sbom);
        Assertions.assertTrue(bom.contains("CycloneDX"), bom);
        Assertions.assertTrue(bom.contains("\"name\": \"hello\""), bom);
        Path lock = m.resolve("target/hl/lock.tson");
        Assertions.assertTrue(Files.isRegularFile(lock), "target/hl/lock.tson");
        String lockJson = Files.readString(lock);
        Assertions.assertTrue(lockJson.contains("\"module\": \"com.example:hello#1.0\""), lockJson);
        Assertions.assertTrue(lockJson.contains("\"reproducible\": true"), lockJson);
        Out run = hl(m, "run", "--", "x", "y");
        Assertions.assertEquals(0, run.code, run.err);
        Assertions.assertTrue(run.out.contains("Hello from hello"), run.out);
        Assertions.assertEquals(0, hl(m, "clean").code);
        Assertions.assertFalse(Files.exists(m.resolve("target")));
    }

    @Test
    public void aWorkspaceBuildsItsModulesInDependencyOrder() throws Exception {
        Path dir = Files.createTempDirectory("hl-ws");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:ws#1\" {\n  modules { \"app\" \"core\" }\n}\n");
        Path core = dir.resolve("core");
        Path app = dir.resolve("app");
        Files.createDirectories(core.resolve("src/main/hl/lib"));
        Files.createDirectories(app.resolve("src/main/hl/app"));
        Files.writeString(core.resolve("module.hl"), "def module \"g:core#1\" { }\n");
        Files.writeString(app.resolve("module.hl"), "def module \"g:app#1\" {\n  deps { \"g:core#1\" }\n}\n");
        Files.writeString(core.resolve("src/main/hl/lib/Greeter.hl"), "def package lib;\ntype Greeter(String who) { fun String hello() -> \"hello \" + who; }\n");
        Files.writeString(app.resolve("src/main/hl/app/Main.hl"), "def package app;\nimport lib.*;\nfun void main(String[] args) { println(Greeter(\"ws\").hello()); }\n");
        System.setProperty("hl.skipDeps", "true");// `g:core#1` is a workspace module, not something to fetch
        try {
            Out r = hl(dir, "run", "--module", "app");
            Assertions.assertEquals(0, r.code, r.err + r.out);
            Assertions.assertTrue(r.out.contains("hello ws"), r.out);
            Assertions.assertTrue(r.out.indexOf("core") < r.out.indexOf("app") || r.out.contains("building core"), r.out);
            Path rootBom = dir.resolve("target/sbom.json");
            Assertions.assertTrue(Files.isRegularFile(rootBom), "the aggregator emits a merged workspace SBOM");
            String bom = Files.readString(rootBom);
            Assertions.assertTrue(bom.contains("\"name\": \"ws\""), bom);
            Assertions.assertTrue(bom.contains("\"name\": \"core\"") && bom.contains("\"name\": \"app\""), bom);
        } finally {
            System.clearProperty("hl.skipDeps");
        }
    }

    @Test
    public void filesCompileWithoutAModule() throws Exception {
        Path dir = Files.createTempDirectory("hl-files");
        Files.writeString(dir.resolve("hello.hl"), "println(\"hi\");\n");
        Out r = hl(dir, "run", "hello.hl");
        Assertions.assertEquals(0, r.code, r.err);
        Assertions.assertTrue(r.out.contains("hi"), r.out);
        Files.writeString(dir.resolve("bad.hl"), "@dialect prelude;\nvar Int x = nope(1);\n");
        Assertions.assertEquals(1, hl(dir, "build", "bad.hl").code, "a compile error is exit code 1");
    }

    @Test
    public void moduleCanTargetAConfiguredJavaRelease() throws Exception {
        Path dir = Files.createTempDirectory("hl-release");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:rel#1.0\" {\n"
                + "  props { java.release = \"17\" }\n}\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\ndef package app;\n"
                + "fun void main(String[] args) { println(1); }\n");
        Out build = hl(dir, "build");
        Assertions.assertEquals(0, build.code, build.err + build.out);
        Path mainClass;
        try (java.util.stream.Stream<Path> found = Files.walk(dir.resolve("target"))) {
            mainClass = found.filter(p -> p.toString().endsWith(".class")
                    && !p.getFileName().toString().equals("module-info.class")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(mainClass, "compiled class file");
        byte[] bytes = Files.readAllBytes(mainClass);
        int major = ((bytes[6] & 0xff) << 8) | (bytes[7] & 0xff);
        Assertions.assertEquals(61, major, "Java 17 class file major version");
    }

    @Test
    public void jpmsModuleInfoIsGeneratedWhenEnabled() throws Exception {
        Path dir = Files.createTempDirectory("hl-jpms");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:jpms#1.0\" {\n"
                + "  props { hl.jpms = \"true\" }\n}\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\ndef package app;\n"
                + "fun void main(String[] args) { println(\"jpms ok\"); }\n");
        Path internal = dir.resolve("src/main/hl/internal/Secret.hl");
        Files.createDirectories(internal.getParent());
        Files.writeString(internal, "@private def package internal;\ntype Secret();\n");
        Out build = hl(dir, "build");
        Assertions.assertEquals(0, build.code, build.err + build.out);
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(dir.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar, "the module jar");
        byte[] moduleInfoBytes;
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.jar.JarEntry moduleInfo = jf.getJarEntry("module-info.class");
            Assertions.assertNotNull(moduleInfo, "module-info.class is in the jar");
            moduleInfoBytes = jf.getInputStream(moduleInfo).readAllBytes();
        }
        String moduleInfoText = new String(moduleInfoBytes, StandardCharsets.ISO_8859_1);
        Assertions.assertTrue(moduleInfoText.contains("com.example.jpms"), moduleInfoText);
        Assertions.assertTrue(moduleInfoText.contains("com/example"), moduleInfoText);
        Assertions.assertFalse(moduleInfoText.contains("internal"), moduleInfoText);
    }

    @Test
    public void templateDefinitionsArePackagedInTheModuleJar() throws Exception {
        Path dir = Files.createTempDirectory("hl-tpljar");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:tpl#1.0\" { }\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\n@template type Box<\\T> { fun String tag() -> \"box\"; }\n"
                + "type C();\nfun void main(String[] args) { println(Box<C>().tag()); }\n");
        Out build = hl(dir, "build");
        Assertions.assertEquals(0, build.code, build.err + build.out);
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(dir.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar);
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.jar.JarEntry t = jf.getJarEntry("META-INF/hl/templates/Box.hl");
            Assertions.assertNotNull(t, "the template definition is in the jar");
            String text = new String(jf.getInputStream(t).readAllBytes(), StandardCharsets.UTF_8);
            Assertions.assertTrue(text.contains("Box") && text.contains("@template") && text.contains("tag"), text);
        }
    }

    @Test
    public void templatesFromDependencyModulesExpandInTheConsumer() throws Exception {
        Path dir = Files.createTempDirectory("hl-tpldep");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:ws#1\" {\n  modules { \"core\" \"app\" }\n}\n");
        Path core = dir.resolve("core");
        Path app = dir.resolve("app");
        Path coreSrc = core.resolve("src/main/hl/lib");
        Path appSrc = app.resolve("src/main/hl/app");
        Files.createDirectories(coreSrc);
        Files.createDirectories(appSrc);
        Files.writeString(core.resolve("module.hl"), "def module \"g:core#1\" { }\n");
        Files.writeString(coreSrc.resolve("Tpl.hl"), "@dialect prelude;\ndef package lib;\n"
                + "@template type Pair<\\T> { fun String tag() -> \"pair\"; }\n");
        Files.writeString(app.resolve("module.hl"), "def module \"g:app#1\" { deps { \"g:core#1\" } }\n");
        Files.writeString(appSrc.resolve("Main.hl"), "@dialect prelude;\ndef package app;\ntype C();\n"
                + "fun void main(String[] args) { var p = Pair<C>(); println(p.tag()); }\n");
        System.setProperty("hl.skipDeps", "true");
        try {
            Out build = hl(dir, "run", "--module", "app");
            Assertions.assertEquals(0, build.code, build.err + build.out);
            Assertions.assertTrue(build.out.contains("pair"), build.out);
        } finally {
            System.clearProperty("hl.skipDeps");
        }
    }

    @Test
    public void selfContainedModuleJarIncludesRuntimeAndRunsStandalone() throws Exception {
        Path dir = Files.createTempDirectory("hl-standalone");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:standalone#1.0\" {\n"
                + "  props { hl.selfContained = \"true\" }\n}\n");
        Path src = dir.resolve("src/main/hl/standalone/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\ndef package standalone;\n"
                + "fun void main(String[] args) { println(\"standalone \" + (2 + 2)); }\n");
        Out build = hl(dir, "build");
        Assertions.assertEquals(0, build.code, build.err + build.out);
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(dir.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar, "the module jar");
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            Assertions.assertNotNull(jf.getJarEntry("net/hl/lang/HDefaults.class"), "runtime classes are in the jar");
            
        }
        Process p = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-jar", jar.toString())
                .redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals(0, p.waitFor(), output);
        Assertions.assertTrue(output.contains("standalone 4"), output);
    }

    @Test
    public void moduleMetadataCarriesDeterministicCompileCacheKeys() throws Exception {
        Path dir = Files.createTempDirectory("hl-cachekey");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:ck#1.0\" { }\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\ndef package app;\nfun void main(String[] args) { println(1); }\n");
        Assertions.assertEquals(0, hl(dir, "build").code);
        String lock1 = Files.readString(dir.resolve("target/hl/lock.tson"));
        String mod1 = Files.readString(dir.resolve("target/hl/classes/META-INF/hl/module.tson"));
        String key1 = lock1.replaceAll("(?s).*\"cacheKey\": \"([0-9a-f]+)\".*", "$1");
        Assertions.assertEquals(64, key1.length(), key1);
        Assertions.assertTrue(mod1.contains("\"cacheKey\": \"" + key1 + "\""), mod1);
        Assertions.assertEquals(0, hl(dir, "clean").code);
        Assertions.assertEquals(0, hl(dir, "build").code);
        String lock2 = Files.readString(dir.resolve("target/hl/lock.tson"));
        Assertions.assertTrue(lock2.contains("\"cacheKey\": \"" + key1 + "\""), lock2);
        Files.writeString(src, "@dialect prelude;\ndef package app;\nfun void main(String[] args) { println(2); }\n");
        Assertions.assertEquals(0, hl(dir, "build").code);
        String lock3 = Files.readString(dir.resolve("target/hl/lock.tson"));
        String key3 = lock3.replaceAll("(?s).*\"cacheKey\": \"([0-9a-f]+)\".*", "$1");
        Assertions.assertNotEquals(key1, key3, "source changes change the cache key");
    }

    @Test
    public void repeatedBuildsProduceTheSameJarBytes() throws Exception {
        Path dir = Files.createTempDirectory("hl-repro");
        Assertions.assertEquals(0, hl(dir, "new", "com.example:repro#1.0").code);
        Path m = dir.resolve("repro");
        Assertions.assertEquals(0, hl(m, "build").code);
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(m.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar, "the module jar");
        byte[] first = Files.readAllBytes(jar);
        Assertions.assertEquals(0, hl(m, "clean").code);
        Assertions.assertEquals(0, hl(m, "build").code);
        byte[] second = Files.readAllBytes(jar);
        Assertions.assertArrayEquals(first, second, "repeated builds produce identical jar bytes");
    }

    @Test
    public void completionPrintsScriptsForCommandsAndOptions() throws Exception {
        Path dir = Files.createTempDirectory("hl-completion");
        Out bash = hl(dir, "completion", "bash");
        Assertions.assertEquals(0, bash.code, bash.err);
        Assertions.assertTrue(bash.out.contains("complete -F _hl hl"), bash.out);
        Assertions.assertTrue(bash.out.contains("publish") && bash.out.contains("--offline") && bash.out.contains("--module"), bash.out);
        Out zsh = hl(dir, "completion", "zsh");
        Assertions.assertEquals(0, zsh.code, zsh.err);
        Assertions.assertTrue(zsh.out.contains("#compdef hl") && zsh.out.contains("_describe"), zsh.out);
        Out fish = hl(dir, "completion", "fish");
        Assertions.assertEquals(0, fish.code, fish.err);
        Assertions.assertTrue(fish.out.contains("complete -c hl") && fish.out.contains("sync-maven"), fish.out);
        Assertions.assertEquals(2, hl(dir, "completion", "nope").code);
        Assertions.assertEquals(2, hl(dir, "completion").code);
    }

    @Test
    public void usageErrorsAreExitCodeTwo() throws Exception {
        Path dir = Files.createTempDirectory("hl-usage");
        Assertions.assertEquals(2, hl(dir, "--nope").code);
        Assertions.assertEquals(2, hl(dir, "build", "--format", "xml").code);
        Assertions.assertEquals(2, hl(dir, "sync-maven", "--c").code, "sync-maven is for the Java backend");
        Assertions.assertEquals(2, hl(dir, "new", "g:a", "--single-file", "--workspace").code);
        Assertions.assertEquals(2, hl(dir, "build").code, "no module.hl here or above");
    }

    @Test
    public void helpAndVersion() throws Exception {
        Path dir = Files.createTempDirectory("hl-help");
        Out h = hl(dir, "help");
        Assertions.assertEquals(0, h.code);
        for (String c : new String[]{"new", "build", "run", "test", "clean", "deps", "check", "sync-maven", "check-maven", "publish"}) {
            Assertions.assertTrue(h.out.contains(c), c);
        }
        Assertions.assertTrue(hl(dir, "--version").out.startsWith("hl "));
        Assertions.assertEquals(0, hl(dir).code, "no argument prints the help");
    }

    @Test
    public void depsAndTheMavenSyncOfAModule() throws Exception {
        Path dir = Files.createTempDirectory("hl-deps");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:m#1.0\" {\n  deps { \"org.example:util#2.0\"; \"org.junit.jupiter:junit-jupiter#5.10.2\" for test }\n}\n");
        Out deps = hl(dir, "deps");
        Assertions.assertEquals(0, deps.code, deps.err);
        Assertions.assertTrue(deps.out.contains("org.example:util"), deps.out);
        Out depsJson = hl(dir, "deps", "--format", "json");
        Assertions.assertEquals(0, depsJson.code, depsJson.err);
        Assertions.assertTrue(depsJson.out.contains("\"coordinate\": \"org.example:util#2.0\""), depsJson.out);
        Assertions.assertTrue(depsJson.out.contains("\"scope\": \"compile\"") && depsJson.out.contains("\"file\": \"module.hl\""), depsJson.out);
        Out driftJson = hl(dir, "check-maven", "--format", "json");
        Assertions.assertEquals(3, driftJson.code);
        Assertions.assertTrue(driftJson.out.contains("\"inSync\": false") && driftJson.out.contains("pom.xml"), driftJson.out);
        Assertions.assertEquals(3, hl(dir, "check-maven").code, "no pom yet: drift");
        Assertions.assertEquals(0, hl(dir, "sync-maven").code);
        Assertions.assertTrue(Files.isRegularFile(dir.resolve("pom.xml")));
        Assertions.assertEquals(0, hl(dir, "check-maven").code, "the pom is in sync");
        Out syncJson = hl(dir, "check-maven", "--format", "json");
        Assertions.assertEquals(0, syncJson.code, syncJson.err);
        Assertions.assertTrue(syncJson.out.contains("\"inSync\": true"), syncJson.out);
    }

    @Test
    public void checkProducesStructuredJsonAndReportsConflicts() throws Exception {
        Path dir = Files.createTempDirectory("hl-check-json");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:m#1.0\" { }\n");
        Out ok = hl(dir, "check", "--format", "json");
        Assertions.assertEquals(0, ok.code, ok.err);
        Assertions.assertTrue(ok.out.contains("\"ok\": true"), ok.out);
        Assertions.assertTrue(ok.out.contains("\"warnings\": []"), ok.out);
        Files.writeString(dir.resolve("A.hl"), "def deps \"org.example:lib#1.0\";\n");
        Files.writeString(dir.resolve("B.hl"), "def deps \"org.example:lib#2.0\";\n");
        Out bad = hl(dir, "check", "--format", "json");
        Assertions.assertEquals(1, bad.code);
        Assertions.assertTrue(bad.out.contains("\"ok\": false"), bad.out);
        Assertions.assertTrue(bad.out.contains("HL-E-DEP-CONFLICT"), bad.out);
    }

    @Test
    public void theFlagOnlyFormIsStillAcceptedWithAWarning() throws Exception {
        Path dir = Files.createTempDirectory("hl-legacy");
        Files.writeString(dir.resolve("old.hl"), "println(\"legacy\");\n");
        Out r = hl(dir, "--run", "old.hl");
        Assertions.assertEquals(0, r.code, r.err);
        Assertions.assertTrue(r.err.contains("deprecated"), r.err);
        Assertions.assertTrue(r.out.contains("legacy"), r.out);
    }

    @Test
    public void offlineBuildConsumesLockedDependencyJars() throws Exception {
        Path dir = Files.createTempDirectory("hl-lock");
        Path depSrc = dir.resolve("depsrc/dep");
        Files.createDirectories(depSrc);
        Files.writeString(depSrc.resolve("Helper.java"),
                "package dep;\npublic class Helper { public static int value() { return 7; } }\n");
        Path depClasses = Files.createDirectories(dir.resolve("depclasses"));
        Process javac = new ProcessBuilder(System.getProperty("java.home") + "/bin/javac", "-d", depClasses.toString(),
                depSrc.resolve("Helper.java").toString()).redirectErrorStream(true).start();
        String javacOut = new String(javac.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals(0, javac.waitFor(), javacOut);
        Path jar = dir.resolve("fake-9.9.jar");
        Process jarTool = new ProcessBuilder(System.getProperty("java.home") + "/bin/jar", "cf", jar.toString(),
                "-C", depClasses.toString(), ".").redirectErrorStream(true).start();
        String jarOut = new String(jarTool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals(0, jarTool.waitFor(), jarOut);
        String sha = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        Files.writeString(dir.resolve("module.hl"),
                "def module \"com.example:locked#1.0\" {\n  deps { \"org.example:fake#9.9\" }\n}\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "@dialect prelude;\ndef package app;\nimport dep.Helper;\n"
                + "fun void main(String[] args) { println(Helper.value()); }\n");
        Path lock = dir.resolve("target/hl/lock.tson");
        Files.createDirectories(lock.getParent());
        String escaped = jar.toString().replace("\\", "\\\\").replace("\"", "\\\"");
        Files.writeString(lock, "{\n  \"version\": 1,\n  \"module\": \"com.example:locked#1.0\",\n"
                + "  \"dependencies\": [{\"coordinate\": \"org.example:fake#9.9\", \"file\": \"" + escaped
                + "\", \"sha256\": \"" + sha + "\"}],\n  \"jars\": [{\"path\": \"" + escaped
                + "\", \"sha256\": \"" + sha + "\"}]\n}\n");
        Out run = hl(dir, "run", "--offline");
        Assertions.assertEquals(0, run.code, run.err + run.out);
        Assertions.assertTrue(run.out.contains("7"), run.out);
    }

    @Test
    public void jpmsDependencyNonExportedPackagesCannotBeImported() throws Exception {
        Path dir = Files.createTempDirectory("hl-jpms-dep");
        Path modSrc = dir.resolve("modsrc");
        Files.createDirectories(modSrc.resolve("api"));
        Files.createDirectories(modSrc.resolve("internal"));
        Files.writeString(modSrc.resolve("module-info.java"),
                "module dep.mod { exports api; }\n");
        Files.writeString(modSrc.resolve("api/Api.java"),
                "package api; public class Api { public static int value() { return 3; } }\n");
        Files.writeString(modSrc.resolve("internal/Hidden.java"),
                "package internal; public class Hidden { public static int value() { return 4; } }\n");
        Path classes = Files.createDirectories(dir.resolve("depclasses"));
        Process javac = new ProcessBuilder(System.getProperty("java.home") + "/bin/javac", "-d", classes.toString(),
                modSrc.resolve("module-info.java").toString(), modSrc.resolve("api/Api.java").toString(),
                modSrc.resolve("internal/Hidden.java").toString()).redirectErrorStream(true).start();
        String javacOut = new String(javac.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals(0, javac.waitFor(), javacOut);
        Path jar = dir.resolve("dep-1.0.jar");
        Process jarTool = new ProcessBuilder(System.getProperty("java.home") + "/bin/jar", "cf", jar.toString(),
                "-C", classes.toString(), ".").redirectErrorStream(true).start();
        String jarOut = new String(jarTool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Assertions.assertEquals(0, jarTool.waitFor(), jarOut);
        String sha = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        Files.writeString(dir.resolve("module.hl"),
                "def module \"com.example:consumer#1.0\" {\n  deps { \"org.example:dep#1.0\" }\n}\n");
        Path src = dir.resolve("src/main/hl/app/Main.hl");
        Files.createDirectories(src.getParent());
        String escaped = jar.toString().replace("\\", "\\\\").replace("\"", "\\\"");
        Path lock = dir.resolve("target/hl/lock.tson");
        Files.createDirectories(lock.getParent());
        Files.writeString(lock, "{\n  \"version\": 1,\n  \"dependencies\": [{\"coordinate\": \"org.example:dep#1.0\", \"file\": \""
                + escaped + "\", \"sha256\": \"" + sha + "\"}],\n  \"jars\": [{\"path\": \"" + escaped
                + "\", \"sha256\": \"" + sha + "\"}]\n}\n");
        Files.writeString(src, "@dialect prelude;\ndef package app;\nimport api.Api;\n"
                + "fun void main(String[] args) { println(Api.value()); }\n");
        Out ok = hl(dir, "run", "--offline");
        Assertions.assertEquals(0, ok.code, ok.err + ok.out);
        Assertions.assertTrue(ok.out.contains("3"), ok.out);
        Files.writeString(src, "@dialect prelude;\ndef package app;\nimport internal.Hidden;\n"
                + "fun void main(String[] args) { println(Hidden.value()); }\n");
        Out bad = hl(dir, "build", "--offline");
        Assertions.assertEquals(1, bad.code);
        Assertions.assertTrue(bad.err.contains("package internal is not exported"), bad.err);
    }

    @Test
    public void privatePackagesAreNotImportableByOtherModules() throws Exception {
        Path dir = Files.createTempDirectory("hl-privpkg");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:ws#1\" {\n  modules { \"core\" \"app\" }\n}\n");
        Path core = dir.resolve("core");
        Path app = dir.resolve("app");
        Files.createDirectories(core.resolve("src/main/hl/internal"));
        Files.createDirectories(app.resolve("src/main/hl/app"));
        Files.writeString(core.resolve("module.hl"), "def module \"g:core#1\" { }\n");
        Files.writeString(core.resolve("src/main/hl/internal/Secret.hl"),
                "@dialect prelude;\n@private def package internal;\ntype Secret(Int value);\n");
        Files.writeString(app.resolve("module.hl"), "def module \"g:app#1\" { deps { \"g:core#1\" } }\n");
        Files.writeString(app.resolve("src/main/hl/app/Main.hl"),
                "@dialect prelude;\ndef package app;\nimport internal.*;\nfun void main(String[] args) { println(Secret(1).value); }\n");
        System.setProperty("hl.skipDeps", "true");
        try {
            Out r = hl(dir, "build", "--module", "app");
            Assertions.assertEquals(1, r.code);
            Assertions.assertTrue(r.err.contains("package internal is private"), r.err);
            Files.writeString(app.resolve("src/main/hl/app/Main.hl"),
                    "@dialect prelude;\ndef package app;\nfun void main(String[] args) { println(1); }\n");
            Assertions.assertEquals(0, hl(dir, "build", "--module", "app").code);
        } finally {
            System.clearProperty("hl.skipDeps");
        }
    }

    @Test
    public void aNewWorkspaceRunsItsTestsAndPublishesToAFileRepository() throws Exception {
        Path plugin = java.nio.file.Paths.get(System.getProperty("user.home"),
                ".m2/repository/net/thevpc/hl/hadra-maven-plugin/1.2.0.0/hadra-maven-plugin-1.2.0.0.jar");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(plugin), "the local Maven plugin is installed");
        Path repo = Files.createTempDirectory("hl-pub-repo");
        Path dir = Files.createTempDirectory("hl-wsnew");
        Assertions.assertEquals(0, hl(dir, "new", "com.example:suite#1.0", "--workspace").code);
        Path app = dir.resolve("suite/app");
        Files.writeString(app.resolve("module.hl"), "def module \"com.example:app#1.0\" {\n"
                + "  deps { \"org.junit.jupiter:junit-jupiter#5.10.2\" for test; }\n"
                + "  repositories { @id(\"local-pub\") @publish \"" + repo.toUri() + "\" }\n"
                + "}\n");
        Path test = app.resolve("src/test/hl/com/example/app/AppTest.hl");
        Files.createDirectories(test.getParent());
        Files.writeString(test, "def package com.example.app;\nimport org.junit.jupiter.api.*;\nimport org.junit.jupiter.api.Assertions.*;\n"
                + "type AppTest() {\n  @Test fun void adds() { Assertions.assertEquals(4, 2 + 2); }\n}\n");
        Out testRun = hl(dir.resolve("suite"), "--offline", "test");
        Assertions.assertEquals(0, testRun.code, testRun.err + testRun.out);
        Assertions.assertTrue(Files.isRegularFile(app.resolve("target/surefire-reports/com.example.app.AppTest.txt")),
                "Maven ran the HL test class");
        Out publish = hl(app, "publish", "--skip-tests");
        Assertions.assertEquals(0, publish.code, publish.err + publish.out);
        Assertions.assertTrue(Files.isRegularFile(repo.resolve("com/example/app/1.0/app-1.0.jar")),
                "the published jar is in the file repository");
        Assertions.assertTrue(Files.isRegularFile(repo.resolve("com/example/app/1.0/app-1.0-sources.jar")),
                "the published sources jar is in the file repository");
        Assertions.assertTrue(Files.isRegularFile(repo.resolve("com/example/app/1.0/app-1.0-javadoc.jar")),
                "the published javadoc jar is in the file repository");
    }

    @Test
    public void anAutoDependencyBringsTheDefaultEnvironmentOfItsModule() throws Exception {
        Path dir = Files.createTempDirectory("hl-auto");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:ws#1\" {\n  modules { \"core\" \"app\" \"plain\" }\n}\n");
        Path core = dir.resolve("core");
        Path app = dir.resolve("app");
        Path plain = dir.resolve("plain");
        Files.createDirectories(core.resolve("src/main/hl/lib"));
        Files.createDirectories(app.resolve("src/main/hl/app"));
        Files.createDirectories(plain.resolve("src/main/hl/plain"));
        Files.writeString(core.resolve("module.hl"), "def module \"g:core#1\" { }\ndef import lib.*;\ndef import java.util.*;\n");
        Files.writeString(core.resolve("src/main/hl/lib/Greeter.hl"), "def package lib;\ntype Greeter(String who) { fun String hello() -> \"hello \" + who; }\n");
        Files.writeString(app.resolve("module.hl"), "def module \"g:app#1\" { }\n@auto def deps \"g:core#1\";\n");
        Files.writeString(app.resolve("src/main/hl/app/Main.hl"),
                "def package app;\nfun void main(String[] args) { var List<String> l = List.of(Greeter(\"auto\").hello()); println(l); }\n");
        // a module that depends on core without `@auto` gets nothing
        Files.writeString(plain.resolve("module.hl"), "def module \"g:plain#1\" {\n  deps { \"g:core#1\" }\n}\n");
        Files.writeString(plain.resolve("src/main/hl/plain/Main.hl"),
                "def package plain;\nfun void main(String[] args) { println(Greeter(\"x\").hello()); }\n");
        System.setProperty("hl.skipDeps", "true");
        try {
            Out r = hl(dir, "run", "--module", "app");
            Assertions.assertEquals(0, r.code, r.err + r.out);
            Assertions.assertTrue(r.out.contains("[hello auto]"), r.out);
            Assertions.assertTrue(Files.readString(core.resolve("target/hl/classes/META-INF/hl/env.hl")).contains("def import lib.*;"),
                    "the module carries its environment");
            Assertions.assertEquals(1, hl(dir, "build", "--module", "plain").code, "no `@auto`: the types of core are not imported");
        } finally {
            System.clearProperty("hl.skipDeps");
        }
    }

    @Test
    public void moduleIndexListsImportsSyntaxAndResolutionDeclarations() throws Exception {
        Path dir = Files.createTempDirectory("hl-index");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:idx#1.0\" {\n}\n"
                + "def import java.util.*;\ndef syntax query;\n");
        Path src = dir.resolve("src/main/hl/idx/Main.hl");
        Files.createDirectories(src.getParent());
        Path internal = dir.resolve("src/main/hl/internal/Secret.hl");
        Files.createDirectories(internal.getParent());
        Files.writeString(internal, "@private def package internal;\ntype Secret();\n");
        Files.writeString(src, "@dialect prelude;\ndef package idx;\n"
                + "@immutable type Money(Int cents) {\n"
                + "  fun Money plus(Money o) -> Money(cents + o.cents);\n"
                + "  @static fun Money zero() -> Money(0);\n"
                + "}\nfun void main(String[] args) { println(Money(1).plus(Money(2)).cents); }\n");
        Out build = hl(dir, "build");
        Assertions.assertEquals(0, build.code, build.err + build.out);
        Path jar;
        try (java.util.stream.Stream<Path> found = Files.walk(dir.resolve("target"))) {
            jar = found.filter(p -> p.toString().endsWith(".jar")).findFirst().orElse(null);
        }
        Assertions.assertNotNull(jar, "the module jar");
        String indexJson;
        try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jar.toFile())) {
            java.util.jar.JarEntry index = jf.getJarEntry("META-INF/hl/index.tson");
            Assertions.assertNotNull(index, "META-INF/hl/index.tson is in the jar");
            indexJson = new String(jf.getInputStream(index).readAllBytes(), StandardCharsets.UTF_8);
        }
        Assertions.assertTrue(indexJson.contains("\"imports\": [\"java.util.*\"]"), indexJson);
        Assertions.assertTrue(indexJson.contains("\"syntax\": [\"query\"]"), indexJson);
        Assertions.assertTrue(indexJson.contains("\"privatePackages\": [\"internal\"]"), indexJson);
        Assertions.assertTrue(indexJson.contains("\"superTypes\": ["), indexJson);
        Assertions.assertTrue(indexJson.contains("\"kind\": \"method\", \"owner\": \"idx.Money\", \"name\": \"plus\""), indexJson);
        Assertions.assertTrue(indexJson.contains("\"name\": \"zero\"") && indexJson.contains("\"static\""), indexJson);
        Assertions.assertTrue(indexJson.contains("\"kind\": \"field\", \"owner\": \"idx.Money\", \"name\": \"cents\""), indexJson);
    }

    @Test
    public void anAutoDependencyWithoutAnEnvironmentIsAnError() throws Exception {
        Path dir = Files.createTempDirectory("hl-auto2");
        Files.writeString(dir.resolve("module.hl"), "def module \"g:ws#1\" {\n  modules { \"core\" \"app\" }\n}\n");
        Files.createDirectories(dir.resolve("core/src/main/hl/lib"));
        Files.createDirectories(dir.resolve("app/src/main/hl/app"));
        Files.writeString(dir.resolve("core/module.hl"), "def module \"g:core#1\" { }\n");
        Files.writeString(dir.resolve("core/src/main/hl/lib/A.hl"), "def package lib;\ntype A();\n");
        Files.writeString(dir.resolve("app/module.hl"), "def module \"g:app#1\" { }\n@auto def deps \"g:core#1\";\n");
        Files.writeString(dir.resolve("app/src/main/hl/app/Main.hl"), "def package app;\nfun void main(String[] args) { println(1); }\n");
        Out r = hl(dir, "build", "--module", "app");
        Assertions.assertEquals(1, r.code);
        Assertions.assertTrue(r.err.contains("publishes no default environment"), r.err);
    }
}
