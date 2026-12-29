package net.thevpc.hl.test;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The path a first project takes: files on disk, a project made of several of them with no explicit root, `--run`, and the exit status the
 * command line derives from {@code HProject.isSuccessful()}. (HLMain itself lives in the hl module; this drives the same {@link HL} calls.)
 */
public class TestCommandLineRun {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    /**
     * The program runs through the Nuts executor, whose output goes to the workspace terminal and not to {@code System.out},
     * so the programs below write what they print to a file, which is read back here.
     */
    private static String sink(Path dir) {
        return dir.resolve("out.txt").toString().replace("\\", "\\\\");
    }

    private static String read(Path dir) throws java.io.IOException {
        Path f = dir.resolve("out.txt");
        return Files.exists(f) ? Files.readString(f) : "";
    }

    private static HProject run(String stdoutHolder[], Path... files) throws Exception {
        return run(stdoutHolder, java.util.Collections.<String>emptyList(), files);
    }

    private static HProject run(String stdoutHolder[], java.util.List<String> programArgs, Path... files) throws Exception {
        HL hl = HL.create();
        hl.setTask(HTask.RUN, true);
        hl.setProgramArgs(programArgs);
        for (Path f : files) {
            hl.addSourceFile(f.toString());
        }
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, "UTF-8"));
        try {
            HProject p = hl.compile();
            stdoutHolder[0] = buf.toString("UTF-8");
            return p;
        } finally {
            System.setOut(old);
        }
    }

    @Test
    public void severalFilesWithoutARootRunAsOneProject() throws Exception {
        Path dir = Files.createTempDirectory("hl-cli-multi");
        Path a = dir.resolve("model.hl");
        Path b = dir.resolve("main.hl");
        Files.writeString(a, "@dialect prelude;\ntype class Item(String name, Int qty) { fun Int twice() -> qty * 2; }\n");
        Files.writeString(b, "@dialect prelude;\nvar i = Item(\"pen\", 4);\njava.nio.file.Files.writeString(java.nio.file.Path.of(\"" + sink(dir) + "\"), i.name + \" \" + i.twice());\n");
        String[] out = new String[1];
        HProject p = run(out, a, b);
        out[0] = read(dir);
        Assertions.assertTrue(p.isSuccessful(), "several files must compile without --root");
        Assertions.assertTrue(out[0].contains("pen 8"), "the program must have run, got: " + out[0]);
    }

    @Test
    public void anUnresolvedSymbolFailsTheProject() throws Exception {
        Path dir = Files.createTempDirectory("hl-cli-bad");
        Path a = dir.resolve("bad.hl");
        Files.writeString(a, "@dialect prelude;\nprintln(undefinedName);\n");
        String[] out = new String[1];
        HProject p = run(out, a);
        Assertions.assertFalse(p.isSuccessful());
    }

    @Test
    public void aThrowingProgramFailsTheProjectWithItsOwnFrames() throws Exception {
        Path dir = Files.createTempDirectory("hl-cli-crash");
        Path a = dir.resolve("crash.hl");
        Files.writeString(a, "@dialect prelude;\nfun Int f(Int d) -> 10 / d;\nprintln(f(0));\n");
        String[] out = new String[1];
        HProject p = run(out, a);
        Assertions.assertFalse(p.isSuccessful(), "an exception in the program is a failure");
    }

    @Test
    public void programArgumentsReachMain() throws Exception {
        Path dir = Files.createTempDirectory("hl-cli-args");
        Path a = dir.resolve("args.hl");
        Files.writeString(a, "@dialect prelude;\nfun void main(String[] args) {\n  var sb = StringBuilder();\n  sb.append(\"n=\" + args.length + \"\\n\");\n  for (String s : args) sb.append(s + \"\\n\");\n  java.nio.file.Files.writeString(java.nio.file.Path.of(\"" + sink(dir) + "\"), sb.toString());\n}\n");
        String[] out = new String[1];
        HProject p = run(out, java.util.Arrays.asList("alpha", "b c"), a);
        out[0] = read(dir);
        Assertions.assertTrue(p.isSuccessful());
        Assertions.assertTrue(out[0].contains("n=2") && out[0].contains("alpha") && out[0].contains("b c"), "got: " + out[0]);
    }

    @Test
    public void aModuleFolderWithPackagesRuns() throws Exception {
        Path dir = Files.createTempDirectory("hl-cli-module");
        Files.writeString(dir.resolve("module.hl"), "def module \"com.example:shop#1.0.0\" {\n}\n");
        Path model = Files.createDirectories(dir.resolve("src/main/hl/shop/model"));
        Path app = Files.createDirectories(dir.resolve("src/main/hl/shop/app"));
        Files.writeString(model.resolve("Item.hl"), "@dialect prelude;\npackage shop.model;\n@immutable type class Item(String name, Int qty, Double price) {\n  fun Double total() -> qty * price;\n}\n");
        Files.writeString(app.resolve("Main.hl"), "@dialect prelude;\npackage shop.app;\nimport shop.model.*;\nfun void main(String[] args) {\n  java.nio.file.Files.writeString(java.nio.file.Path.of(\"" + sink(dir) + "\"), \"total=\" + Item(\"pen\", 3, 1.5).total() + \" args=\" + args.length);\n}\n");
        String[] out = new String[1];
        HProject p = run(out, java.util.Arrays.asList("x"), dir);
        out[0] = read(dir);
        Assertions.assertTrue(p.isSuccessful(), "a module folder must compile");
        Assertions.assertTrue(out[0].contains("total=4.5 args=1"), "got: " + out[0]);
    }
}
