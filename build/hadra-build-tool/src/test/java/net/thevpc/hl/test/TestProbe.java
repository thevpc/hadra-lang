package net.thevpc.hl.test;

import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.*;

/** scratch: compiles each file named by -Dprobe.files (comma separated) and prints the error count */
public class TestProbe {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @Test
    public void probe() throws Exception {
        String files = System.getProperty("probe.files");
        if (files == null) return;
        for (String f : files.split(",")) {
            String text = new String(Files.readAllBytes(Paths.get(f)));
            System.out.println("PROBE " + f + " errors=" + TestHelper.compileOnlyText(null, text).getErrorCount());
        }
    }
}
