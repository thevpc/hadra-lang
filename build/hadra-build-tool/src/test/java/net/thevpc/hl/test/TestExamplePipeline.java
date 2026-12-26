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

/** the second project (doc/examples/pipeline): generics with static factories, abstract classes, statics, a user construct */
public class TestExamplePipeline {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String read(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("../../doc/examples/pipeline", name)), StandardCharsets.UTF_8);
    }

    @Test
    public void pipelineProjectRuns() throws IOException {
        RunHelper.Result r = RunHelper.runSources(read("Result.hl"), read("main.hl"));
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("26\n1\ndouble\nv=21\nfalse\nboom\n2\n2\n1\n", r.stdout, r.toString());
    }
}
