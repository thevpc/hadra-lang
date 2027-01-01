package net.hl.ide.hl4nb.editor.semantic;

import java.util.List;
import java.util.stream.Collectors;
import net.hl.ide.hl4nb.project.HLnbProjectState;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbCompletionEngineTest {

    private static List<HLnbCompletionItem> complete(String code, int caret, HLnbProjectState state) {
        return HLnbCompletionEngine.complete(code, caret, state);
    }

    private static boolean hasName(List<HLnbCompletionItem> items, String name) {
        return items.stream().anyMatch(i -> i.name.equals(name));
    }

    private static HLnbCompletionItem find(List<HLnbCompletionItem> items, String name, HLnbCompletionItem.Kind kind) {
        return items.stream().filter(i -> i.name.equals(name) && i.kind == kind).findFirst().orElse(null);
    }

    @Test
    public void completesKeywordsAndTypes() {
        HLnbProjectState state = new HLnbProjectState("<test>");
        List<HLnbCompletionItem> keywordItems = complete("ret", 3, state);
        assertTrue(hasName(keywordItems, "return"), keywordItems.stream().map(i -> i.name).collect(Collectors.toList()).toString());

        List<HLnbCompletionItem> typeItems = complete("Str", 3, state);
        HLnbCompletionItem string = find(typeItems, "String", HLnbCompletionItem.Kind.CLASS);
        assertNotNull(string, typeItems.stream().map(i -> i.name + ":" + i.kind).collect(Collectors.toList()).toString());
        assertEquals("String", string.insertPrefix);
        assertEquals(0, string.anchorOffset);
    }

    @Test
    public void completesLocalsFieldsAndFunctionsInCurrentFile() {
        HLnbProjectState state = new HLnbProjectState("<test>");
        String code = "class Foo {\n"
                + "  int count;\n"
                + "  fun int add(int a, int b) { return a + b; }\n"
                + "}\n"
                + "fun void main(String[] args) {\n"
                + "  int total = 3;\n"
                + "  Foo f;\n"
                + "  \n"
                + "}\n";
        int caret = code.indexOf("  \n}") + 2;
        List<HLnbCompletionItem> items = complete(code, caret, state);
        assertNotNull(find(items, "total", HLnbCompletionItem.Kind.VARIABLE),
                items.stream().map(i -> i.name + ":" + i.kind).collect(Collectors.toList()).toString());
        assertNotNull(find(items, "f", HLnbCompletionItem.Kind.VARIABLE));
        assertNotNull(find(items, "add", HLnbCompletionItem.Kind.METHOD));
        assertNotNull(find(items, "println", HLnbCompletionItem.Kind.METHOD));
    }

    @Test
    public void completesMembersOfCurrentFileTypes() {
        HLnbProjectState state = new HLnbProjectState("<test>");
        String code = "class Foo {\n"
                + "  int count;\n"
                + "  String name;\n"
                + "  fun int value(int a) { return a; }\n"
                + "}\n"
                + "Foo f;\n"
                + "f.";
        List<HLnbCompletionItem> items = complete(code, code.length(), state);
        assertNotNull(find(items, "count", HLnbCompletionItem.Kind.FIELD),
                items.stream().map(i -> i.name + ":" + i.kind).collect(Collectors.toList()).toString());
        assertNotNull(find(items, "name", HLnbCompletionItem.Kind.FIELD));
        assertNotNull(find(items, "value", HLnbCompletionItem.Kind.METHOD));
        // dots must not spam keywords
        assertNull(find(items, "return", HLnbCompletionItem.Kind.KEYWORD));
    }

    @Test
    public void completesMembersOfStandardDialectV1Types() {
        HLnbProjectState state = new HLnbProjectState("<test-v1>");
        String code = "def package com.example.demo;\n\n"
                + "type Box(Int count) {\n"
                + "  fun Int value(Int a) -> a + count;\n"
                + "}\n"
                + "var Box b = Box(1);\n"
                + "b.";
        List<HLnbCompletionItem> items = complete(code, code.length(), state);
        assertNotNull(find(items, "count", HLnbCompletionItem.Kind.FIELD),
                items.stream().map(i -> i.name + ":" + i.kind).limit(40).collect(Collectors.toList()).toString());
        assertNotNull(find(items, "value", HLnbCompletionItem.Kind.METHOD));
    }

    @Test
    public void completesMembersOfJdkTypes() {
        HLnbProjectState state = new HLnbProjectState("<test>");
        String code = "String s = \"abc\";\ns.";
        List<HLnbCompletionItem> items = complete(code, code.length(), state);
        HLnbCompletionItem length = find(items, "length", HLnbCompletionItem.Kind.METHOD);
        assertNotNull(length, items.stream().map(i -> i.name + ":" + i.kind).limit(30).collect(Collectors.toList()).toString());
        assertEquals("length(", length.insertPrefix);
        assertNotNull(find(items, "substring", HLnbCompletionItem.Kind.METHOD));
        assertNull(find(items, "wait0", HLnbCompletionItem.Kind.METHOD), "non-public internal methods must not be proposed");
    }
}
