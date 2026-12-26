package net.thevpc.hl.test.util;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.hl.compiler.utils.SetLog;

import javax.tools.*;
import java.io.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compiles HL source to Java, compiles that with javac against the hadra-lang library, runs
 * {@code main} and returns what it printed. This is what "the language works" means: not that the
 * compiler accepts a program but that the program then does the right thing.
 */
public class RunHelper {
    public static class Result {
        public int hlErrors;
        public String javaDiagnostics = "";
        public String stdout = "";
        public Throwable thrown;
        public String generatedJava = "";
        public String errors = "";

        public boolean ok() {
            return hlErrors == 0 && javaDiagnostics.isEmpty() && thrown == null;
        }

        @Override
        public String toString() {
            return "hlErrors=" + hlErrors + " javac=[" + javaDiagnostics + "] thrown=" + thrown + " stdout=[" + stdout + "]\n" + generatedJava;
        }
    }

    public static Result run(String hlSource) {
        return runSources(new String[]{hlSource});
    }

    /** several source files compiled together; the one with a main/top-level code is run */
    public static Result runSources(String... hlSources) {
        Result r = new Result();
        try {
            Path dir = Files.createTempDirectory("hl-run-");
            Path java = dir.resolve("java");
            Path classes = dir.resolve("classes");
            Files.createDirectories(classes);
            SetLog.prepare();
            HL hl = HL.create();
            if (hlSources.length > 1) {
                hl.setProjectRoot("test-project");
            }
            for (int i = 0; i < hlSources.length; i++) {
                hl.addSourceText(hlSources[i], "<user-text-" + i + ">");
            }
            HProject p = hl
                    .setJavaFolder(java.toString()).addTask(HTask.JAVA).addTask(HTask.COMPILE).compile();
            r.hlErrors = p.getErrorCount();
            StringBuilder em = new StringBuilder();
            for (Object m : p.log().toList()) {
                try {
                    em.append(m).append('\n');
                } catch (RuntimeException ignored) {
                    // a message without a position cannot print its range
                }
            }
            r.errors = em.toString();
            List<Path> files = new ArrayList<>();
            if (Files.exists(java)) {
                try (Stream<Path> s = Files.walk(java)) {
                    files = s.filter(x -> x.toString().endsWith(".java")).collect(Collectors.toList());
                }
            }
            if (r.hlErrors > 0) {
                StringBuilder g = new StringBuilder();
                for (Path f : files) {
                    g.append(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)).append('\n');
                }
                r.generatedJava = g.toString();
                return r;
            }
            if (files.isEmpty()) {
                r.javaDiagnostics = "no java generated";
                return r;
            }
            String mainClass = null;
            StringBuilder gen = new StringBuilder();
            for (Path f : files) {
                String text = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
                gen.append(text).append('\n');
                String pkg = "";
                for (String line : text.split("\n")) {
                    if (line.startsWith("package ")) {
                        pkg = line.substring(8).replace(";", "").trim() + ".";
                    }
                }
                if (text.contains("public static void main(String[] args)") && mainClass == null) {
                    mainClass = pkg + f.getFileName().toString().replace(".java", "");
                }
            }
            r.generatedJava = gen.toString();
            String libJar = System.getProperty("user.home") + "/.m2/repository/net/thevpc/hl/hadra-lang/1.2.0.0/hadra-lang-1.2.0.0.jar";
            JavaCompiler jc = ToolProvider.getSystemJavaCompiler();
            DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
            try (StandardJavaFileManager fm = jc.getStandardFileManager(diags, null, StandardCharsets.UTF_8)) {
                List<String> opts = Arrays.asList("-d", classes.toString(), "-cp", libJar, "-proc:none", "-nowarn");
                Boolean ok = jc.getTask(null, fm, diags, opts, null,
                        fm.getJavaFileObjectsFromPaths(files)).call();
                if (!ok) {
                    r.javaDiagnostics = diags.getDiagnostics().stream()
                            .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                            .map(d -> d.getLineNumber() + ": " + d.getMessage(null))
                            .collect(Collectors.joining(" | "));
                    return r;
                }
            }
            if (mainClass == null) {
                r.javaDiagnostics = "no main class";
                return r;
            }
            PrintStream old = System.out;
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (URLClassLoader cl = new URLClassLoader(new URL[]{classes.toUri().toURL(), new File(libJar).toURI().toURL()},
                    RunHelper.class.getClassLoader())) {
                System.setOut(new PrintStream(buf, true, "UTF-8"));
                cl.loadClass(mainClass).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
            } catch (java.lang.reflect.InvocationTargetException e) {
                r.thrown = e.getCause();
            } finally {
                System.setOut(old);
            }
            r.stdout = new String(buf.toByteArray(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (Throwable t) {
            r.thrown = t;
        }
        return r;
    }
}
