package net.thevpc.hl.test;

import net.hl.compiler.parser.HTemplateExpander;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

public class TestTemplateExpander {
    private static String one(String src) {
        return HTemplateExpander.expand(Arrays.asList(src)).get(0);
    }

    @Test
    public void sourceWithoutTemplateIsUntouched() {
        String s = "class Box<T>{ T v; }\nBox<String> b;\n";
        Assertions.assertEquals(s, one(s));
    }

    @Test
    public void staticTypeAndValueAreSpecialised() {
        String out = one("class Vec<T, \\G, int N>{ T[] a; G g; int size()-> N; }\nVec<String, Long, 5> v;\n");
        Assertions.assertTrue(out.contains("class Vec__Long__5<T>"), out);
        Assertions.assertTrue(out.contains("Long g;"), out);
        Assertions.assertTrue(out.contains("size()-> 5;"), out);
        Assertions.assertTrue(out.contains("Vec__Long__5<String> v;"), out);
        Assertions.assertFalse(out.contains("class Vec<"), out);
    }

    @Test
    public void atStaticIsTheSameAsBackslash() {
        String out = one("class Cell<@static G>{ G g; }\nCell<Integer> c;\n");
        Assertions.assertTrue(out.contains("class Cell__Integer"), out);
        Assertions.assertTrue(out.contains("Integer g;"), out);
        Assertions.assertTrue(out.contains("Cell__Integer c;"), out);
    }

    @Test
    public void eachDistinctArgumentListGetsOneClass() {
        String out = one("class Cell<\\G>{ G g; }\nCell<Integer> a;\nCell<Integer> b;\nCell<String> c;\n");
        Assertions.assertEquals(1, count(out, "class Cell__Integer"), out);
        Assertions.assertEquals(1, count(out, "class Cell__String"), out);
    }

    @Test
    public void nameSplicing() {
        String out = one("class Finder<\\G>{ fun G find\\{G}(int i)-> null; }\nFinder<Customer> f;\n");
        Assertions.assertTrue(out.contains("findCustomer(int i)"), out);
    }

    @Test
    public void stringsAndCommentsAreNotRewritten() {
        String out = one("class Cell<\\G>{ String s=\"G\"; // G\n G g; }\nCell<Long> c;\n");
        Assertions.assertTrue(out.contains("\"G\""), out);
        Assertions.assertTrue(out.contains("// G"), out);
        Assertions.assertTrue(out.contains("Long g;"), out);
    }

    @Test
    public void instancesCanUseOtherTemplates() {
        String out = one("class Cell<\\G>{ G g; }\nclass Pair<\\A>{ Cell<A> first; }\nPair<Long> p;\n");
        Assertions.assertTrue(out.contains("class Pair__Long"), out);
        Assertions.assertTrue(out.contains("class Cell__Long"), out);
        Assertions.assertTrue(out.contains("Cell__Long first;"), out);
    }

    @Test
    public void lineCountOfTheUsingCodeIsKept() {
        String src = "class Cell<\\G>{\n G g;\n}\nCell<Long> c;\nint after;\n";
        String out = one(src);
        String[] lines = out.split("\n");
        Assertions.assertEquals("Cell__Long c;", lines[3].trim(), out);
        Assertions.assertEquals("int after;", lines[4].trim(), out);
    }

    @Test
    public void templateInOneSourceUsedInAnother() {
        List<String> out = HTemplateExpander.expand(Arrays.asList("class Cell<\\G>{ G g; }", "Cell<Long> c;"));
        Assertions.assertTrue(out.get(0).contains("class Cell__Long"), out.toString());
        Assertions.assertTrue(out.get(1).contains("Cell__Long c;"), out.toString());
    }

    @Test
    public void selfInstantiationWithGrowingArgumentsIsReported() {
        Assertions.assertThrows(IllegalStateException.class,
                () -> one("class R<\\G>{ R<List<G>> next; }\nR<Long> r;\n"));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }
}
