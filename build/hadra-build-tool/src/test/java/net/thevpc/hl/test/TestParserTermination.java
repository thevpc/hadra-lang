package net.thevpc.hl.test;

import net.hl.compiler.core.HProject;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;

/**
 * The parser must always terminate, whatever the input (SPEC 20.11), and a map literal must be
 * read as one: the closing brace is consumed and its entries are kept.
 */
public class TestParserTermination {
    private static final Duration LIMIT = Duration.ofSeconds(10);

    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static HProject parse(String text) {
        return Assertions.assertTimeoutPreemptively(LIMIT, () -> TestHelper.parseOnlyText(null, text), "parser did not terminate on: " + text);
    }

    @Test
    public void validMapLiteralsTerminateAndParseWithoutErrors() {
        for (String text : new String[]{
                "var m = {1:\"a\"};",
                "var m = {15:\"fifteen\",1:\"one\"};",
                "var m = {15:\"fifteen\",1:\"one\",};",
                "var m = {:};",
                "var m = {1:{2:\"x\",3:\"y\"},4:{5:\"z\"}};",
        }) {
            Assertions.assertEquals(0, parse(text).getErrorCount(), text);
        }
    }

    @Test
    public void malformedMapLiteralsTerminateWithAnError() {
        for (String text : new String[]{
                "var m = {1:\"a\"",
                "var m = {1:\"a\",",
                "var m = {1:\"a\",2",
                "var m = {1:\"a\" 2:\"b\"};",
                "var m = {1:\"a\",2:};",
                "var m = {1:\"a\",,2:\"b\"};",
                "var m = {1:",
                "var m = {1:\"a\" ) };",
        }) {
            Assertions.assertTrue(parse(text).getErrorCount() > 0, "an error is reported for: " + text);
        }
    }

    @Test
    public void theFailExampleThatUsedToHangNowTerminates() {
        // testCompilerFail0042.hl line 15
        parse("var map;\nmap={15:\"fifteen\",1:\"one\"};\nmap+={15:\"fifteen\"};\n");
    }

    /** found by TestParserFuzz: recovery in an annotation argument list consumed nothing at the end of the input */
    @Test
    public void annotationArgumentListsTerminate() {
        for (String text : new String[]{
                "@p(\"x\"!)",
                "{ @ p(\"x\"!) }",
                "j@a.b(\"x",
                "j@ava.lang.System.out.println('H",
                "@p(1 2 3)",
                "@p(1,",
                "@p(",
                "@p(,)",
                "@p(1 !",
        }) {
            parse(text);
        }
        Assertions.assertEquals(0, parse("@p(\"x\", 2) var a = 1;").getErrorCount());
    }
}
