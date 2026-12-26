package net.thevpc.hl.test;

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

/** the first real project (doc/examples/inventory): three files, two packages, compiled together and run */
public class TestExampleInventory {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String read(String name) throws IOException {
        Path p = Paths.get("../../doc/examples/inventory", name);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    public void inventoryProjectRuns() throws IOException {
        RunHelper.Result r = RunHelper.runSources(read("Item.hl"), read("Store.hl"), read("main.hl"));
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(
                "Main shop: 3 items worth 411.25\n"
                        + "medium\n"
                        + "2\n"
                        + "[bolt,nut,gear]\n"
                        + "112\n"
                        + "-1\n"
                        + "duplicate sku A1\n"
                        + "nut/gear\n", r.stdout, r.toString());
    }
}
