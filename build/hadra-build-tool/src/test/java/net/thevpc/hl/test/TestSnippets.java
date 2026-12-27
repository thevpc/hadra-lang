package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.stream.Stream;

/**
 * One small program per language feature a real project uses (try-with-resources, records, enum bodies, regex, threads, time, big numbers, …):
 * each `snippets/x.hl` must compile, run, and print what `snippets/x.out` holds.
 */
public class TestSnippets {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @TestFactory
    public Stream<DynamicTest> snippets() {
        File dir = new File("src/test/resources/net/hl/test/snippets");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".hl"));
        Arrays.sort(files);
        return Arrays.stream(files).map(f -> DynamicTest.dynamicTest(f.getName(), () -> {
            String source = new String(Files.readAllBytes(f.toPath()));
            String expected = new String(Files.readAllBytes(new File(f.getPath().replace(".hl", ".out")).toPath()));
            RunHelper.Result r = RunHelper.run(source);
            Assertions.assertTrue(r.ok(), f.getName() + ": " + r);
            Assertions.assertEquals(expected, r.stdout, f.getName());
        }));
    }
}
