package net.hl.ide.hl4nb.editor.semantic;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.api.StructureItem;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbStructureScannerTest {

    @Test
    public void producesNavigatorItemsAndFolds() {
        String code = ""
                + "class Foo {\n"
                + "  int count;\n"
                + "  fun int add(int a, int b) { return a + b; }\n"
                + "}\n"
                + "fun void main(String[] args) {\n"
                + "  println(\"hi\");\n"
                + "}\n";
        HLnbStructureScanner scanner = new HLnbStructureScanner();
        List<? extends StructureItem> items = scanner.scanText(code, null);
        assertEquals(2, items.size());
        StructureItem foo = items.stream().filter(i -> i.getName().equals("Foo")).findFirst().orElse(null);
        assertNotNull(foo);
        assertEquals(ElementKind.CLASS, foo.getKind());
        assertFalse(foo.isLeaf());
        assertTrue(foo.getNestedItems().stream().anyMatch(i -> i.getName().equals("count")
                && i.getKind() == ElementKind.FIELD));
        assertTrue(foo.getNestedItems().stream().anyMatch(i -> i.getName().equals("add")
                && i.getKind() == ElementKind.METHOD));
        StructureItem main = items.stream().filter(i -> i.getName().equals("main")).findFirst().orElse(null);
        assertNotNull(main);
        assertEquals(ElementKind.METHOD, main.getKind());

        Map<String, List<OffsetRange>> folds = scanner.foldsText(code);
        assertFalse(folds.getOrDefault("codeblocks", java.util.Collections.emptyList()).isEmpty());
    }
}
