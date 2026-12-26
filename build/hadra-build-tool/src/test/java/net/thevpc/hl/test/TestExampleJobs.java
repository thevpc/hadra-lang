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

/** the fifth project (doc/examples/jobs): streams, functional interfaces, an executor with futures, atomics */
public class TestExampleJobs {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @Test
    public void jobsProjectRuns() throws IOException {
        String src = new String(Files.readAllBytes(Paths.get("../../doc/examples/jobs/main.hl")), StandardCharsets.UTF_8);
        RunHelper.Result r = RunHelper.run(src);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("160\n[build,lint]\ndeploy\nBUILD|DEPLOY|LINT|TEST\n42\n42\nhello\n11\n320\n4\n70\n", r.stdout, r.toString());
    }
}
