package net.thevpc.hl.test;

import net.hl.compiler.module.HModuleBlock;
import net.hl.compiler.module.HSyncMaven;
import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Every example under doc/examples follows the spec: Standard Dialect v1 (HL-GRAMMAR), a `def module` header first in the module's identity file
 * (§2.3), its committed pom is what `hl sync-maven` would write now (`hl check-maven`), and none of the dialect it replaced is left in it.
 */
public class TestExamplesCompliance {
    private static final Path EXAMPLES = Paths.get("../../doc/examples");

    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static List<Path> dirs() throws IOException {
        try (Stream<Path> s = Files.list(EXAMPLES)) {
            return s.filter(Files::isDirectory).sorted().collect(Collectors.toList());
        }
    }

    private static List<Path> sources(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".hl")).sorted().collect(Collectors.toList());
        }
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    public void everyExampleDeclaresItsModuleAndItsPomIsInSync() throws IOException {
        List<Path> dirs = dirs();
        Assertions.assertTrue(dirs.size() >= 8, "the examples: " + dirs);
        for (Path dir : dirs) {
            Assertions.assertFalse(HSyncMaven.find(dir).isEmpty(), dir + " has no `def module` with coordinates");
            Assertions.assertEquals(0, HSyncMaven.drift(dir).size(), dir + ": poms out of sync, run HSyncMaven sync " + dir);
        }
    }

    @Test
    public void noExampleKeepsTheDialectItReplaced() throws IOException {
        for (Path dir : dirs()) {
            for (Path f : sources(dir)) {
                String t = read(f).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "").replaceAll("\"(\\\\.|[^\"\\\\])*\"", "\"\"");
                String where = f.toString();
                Assertions.assertFalse(t.contains("@dialect v1"), where + ": the spec's directive is `@dialect prelude;`");
                Assertions.assertFalse(t.matches("(?s).*\\binit\\s*\\(.*"), where + ": constructors are `fun this(...)`");
                Assertions.assertFalse(t.matches("(?s).*(^|[;{}])\\s*class\\s+\\w+.*"), where + ": classes are `type class`");
                Assertions.assertFalse(t.matches("(?s).*(^|[;{}])\\s*interface\\s+\\w+.*"), where + ": interfaces are `type interface`");
                Assertions.assertFalse(t.matches("(?s).*(^|[;{}])\\s*enum\\s+\\w+.*"), where + ": enums are `type enum`");
                Assertions.assertFalse(t.matches("(?s).*\\b(int|long|double|boolean)\\s+\\w+\\s*[=;(].*"), where + ": the prelude types are Int, Long, Double, Bool");
                Assertions.assertFalse(t.matches("(?s).*(?<!@)\\bstatic\\s+(fun|var)\\b.*"), where + ": modifiers are annotations (`@static`)");
            }
        }
    }

    @Test
    public void theModuleBlockComesFirstInTheIdentityFile() throws IOException {
        for (Path dir : dirs()) {
            for (Path f : sources(dir)) {
                String text = read(f);
                HModuleBlock b = HModuleBlock.parseHeader(text);
                if (b != null) {
                    String before = text.substring(0, b.start).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "").trim();
                    Assertions.assertEquals("", before, f + ": `def module` must come first in the file");
                }
            }
        }
    }

    @Test
    public void theWorkspaceModulesCompile() throws IOException {
        Path ws = EXAMPLES.resolve("workspace");
        System.setProperty("hl.skipDeps", "true");// the dependencies of these modules are not fetched by a test
        RunHelper.Result core = RunHelper.runSources(read(ws.resolve("core/module.hl")), read(ws.resolve("core/src/main/hl/com/example/core/Money.hl")));
        Assertions.assertEquals(0, core.hlErrors, core.toString());
        RunHelper.Result app = RunHelper.runSources(read(ws.resolve("app/module.hl")), read(ws.resolve("app/src/main/hl/com/example/app/Main.hl")));
        Assertions.assertEquals(0, app.hlErrors, app.toString());
        System.clearProperty("hl.skipDeps");
    }
}
