package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** the fourth project (doc/examples/wordstat): file I/O, a custom exception, static utilities, finally */
public class TestExampleWordstat {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String read(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("../../doc/examples/wordstat", name)), StandardCharsets.UTF_8);
    }

    @Test
    public void wordstatProjectRuns() throws IOException {
        RunHelper.Result r = RunHelper.runSources(read("Text.hl"), read("main.hl"));
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("10 words, 5 distinct\ntop: the\nand=2\ncat=2\nthe=4\nerror: cannot read /no/such/file.txt\ndone\n0\n",
                r.stdout, r.toString());
    }
}
