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

/**
 * The design probe (doc/examples/shopkit) is a program now: value classes and operators, an open enum, primary constructors with
 * superclass calls, templates with `\for`/`\if` and a lexicon, receiver lambdas and initializer blocks, `d"…"`, the dynamic call,
 * `step`, `$`, chained comparisons, `?.`/`??`, `===` on value classes. It is run, not only compiled.
 */
public class TestExampleShopkit {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
        System.setProperty("hl.skipDeps", "true");
    }

    @Test
    public void shopkitRuns() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get("../../doc/examples/shopkit/shopkit.hl")), StandardCharsets.UTF_8);
        RunHelper.Result r = RunHelper.runSources(source);
        Assertions.assertTrue(r.ok(), r.toString());
        // the next states come from a Set: its order is not part of the program
        String out = r.stdout.replace("can go to Shipped\ncan go to Cancelled", "can go to Cancelled\ncan go to Shipped");
        Assertions.assertEquals("[Person#u1]\n"
                + "[Customer#c1]\n"
                + "Order#o-1 for Ana: 1857.70 EUR (ana@example.com)\n"
                + "tier gold, 10% off\n"
                + "== Q1 summary ==\n"
                + "Orders:\n"
                + "  total: 1857.70 EUR\n"
                + "  after discount: 1671.93 EUR\n"
                + "can go to Cancelled\n"
                + "can go to Shipped\n"
                + "899.00 EUR\n"
                + "1905\n"
                + "quarter from month 1: 600, last month 1200\n"
                + "quarter from month 4: 1500, last month 1200\n"
                + "quarter from month 7: 2400, last month 1200\n"
                + "quarter from month 10: 3300, last month 1200\n"
                + "[600,1500,2400,3300]\n"
                + "true\n"
                + "true\n"
                + "Ana\n", out, r.toString());
    }

    @Test
    public void contractReportListsRolesAndEdges() throws IOException {
        String source = new String(Files.readAllBytes(Paths.get("../../doc/examples/shopkit/shopkit.hl")), StandardCharsets.UTF_8);
        String report = net.hl.compiler.stages.HStage01Parser.contractReport(java.util.Collections.singletonList(source));
        Assertions.assertTrue(report.contains("roles: [Domain, Storage, Reporting]"), report);
        Assertions.assertTrue(report.contains("Customer") && report.contains("[Domain]"), report);
        Assertions.assertTrue(report.contains("Repo                             [Storage]"), report);
        Assertions.assertTrue(report.contains("Domain -> Plain"), report);
        String json = net.hl.compiler.stages.HStage01Parser.contractReportJson(java.util.Collections.singletonList(source));
        Assertions.assertTrue(json.contains("\"roles\": [\"Domain\"") && json.contains("\"name\": \"Repo\""), json);
        Assertions.assertTrue(json.contains("\"from\": \"Domain\", \"to\": \"Plain\""), json);
    }
}
