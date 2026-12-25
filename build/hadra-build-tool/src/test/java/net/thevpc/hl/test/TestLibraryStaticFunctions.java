package net.thevpc.hl.test;

import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The language's built-in functions are static methods of library classes (HDefaults, the
 * extension classes). They are only found if a library's {@code static} modifier is recognised as
 * well as Hadra's own annotation form of it.
 */
public class TestLibraryStaticFunctions {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static int errors(String text) {
        return TestHelper.compileOnlyText(null, text).getErrorCount();
    }

    @Test
    public void printlnAndOperatorsFromTheLibraryAreFound() {
        Assertions.assertEquals(0, errors("println(\"hello world\");"));
        Assertions.assertEquals(0, errors("println(1);"));
        Assertions.assertEquals(0, errors("int x=4;\nprintln(x+1);"));
        Assertions.assertEquals(0, errors("String s=\"a\";\nprintln(s+\"b\");"));
        Assertions.assertEquals(0, errors("StringBuilder sb=StringBuilder(\"a\");\nprintln(sb+\"b\");"));
        Assertions.assertEquals(0, errors("StringBuilder sb=StringBuilder(\"a\");\nprintln(\"b\"+sb);"));
        Assertions.assertEquals(0, errors("println(\"n=\"+3);"));
    }

    @Test
    public void unknownFunctionsAreStillErrors() {
        Assertions.assertTrue(errors("printlnnn(\"x\");") > 0);
    }

    @Test
    public void objectIsNotImplicitlyAnInt() {
        Assertions.assertTrue(errors("Object hello=null;\nint i=hello;") > 0);
    }
}
