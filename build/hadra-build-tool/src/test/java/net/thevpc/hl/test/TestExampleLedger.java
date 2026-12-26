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

/** the third project (doc/examples/ledger): an enum, an interface with a default method, switch, maps, string processing */
public class TestExampleLedger {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String read(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("../../doc/examples/ledger", name)), StandardCharsets.UTF_8);
    }

    @Test
    public void ledgerProjectRuns() throws IOException {
        RunHelper.Result r = RunHelper.runSources(read("Kind.hl"), read("main.hl"));
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("1600.5\n3\n1899.5\nSALARY,RENT,FOOD,SAVINGS,\n20.0\n0.0\n10.0\n[len4,len6,len7]\n2\n", r.stdout, r.toString());
    }
}
