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

/** the sixth project (doc/examples/calc): a generic linked stack, an enum with behaviour, a tokenizer and a shunting-yard evaluator */
public class TestExampleCalc {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String read(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("../../doc/examples/calc", name)), StandardCharsets.UTF_8);
    }

    @Test
    public void calcProjectRuns() throws IOException {
        RunHelper.Result r = RunHelper.runSources(read("Stack.hl"), read("Eval.hl"), read("main.hl"));
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("7.0\n9.0\n1.5\n70.0\nba\nempty stack\n2\n", r.stdout, r.toString());
    }
}
