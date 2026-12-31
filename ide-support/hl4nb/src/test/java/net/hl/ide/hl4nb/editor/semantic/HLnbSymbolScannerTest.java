package net.hl.ide.hl4nb.editor.semantic;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbSymbolScannerTest {

    @Test
    public void scansTypesMembersParamsAndLocals() {
        String code = ""
                + "package com.example:demo#1.0;\n"
                + "import java.util.List;\n"
                + "class Foo {\n"
                + "    int count;\n"
                + "    String name;\n"
                + "    constructor(int count) { this.count = count; }\n"
                + "    fun int add(int a, int b) { return a + b; }\n"
                + "    fun String greet(String who) { return \"hi \" + who; }\n"
                + "}\n"
                + "fun void main(String[] args) {\n"
                + "    int total = 3;\n"
                + "    Foo f;\n"
                + "    f.add(total, 1);\n"
                + "}\n";
        HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(code);
        assertFalse(scan.types.isEmpty());
        HLnbSymbolScanner.TypeDecl foo = scan.findType("Foo");
        assertNotNull(foo);
        assertTrue(foo.members.stream().anyMatch(m -> m.kind == HLnbSymbolScanner.SymbolKind.FIELD && m.name.equals("count")));
        assertTrue(foo.members.stream().anyMatch(m -> m.kind == HLnbSymbolScanner.SymbolKind.FIELD && m.name.equals("name")));
        assertTrue(foo.members.stream().anyMatch(m -> m.kind == HLnbSymbolScanner.SymbolKind.CONSTRUCTOR));
        assertTrue(foo.members.stream().anyMatch(m -> m.kind == HLnbSymbolScanner.SymbolKind.METHOD && m.name.equals("add")));
        HLnbSymbolScanner.Symbol add = foo.members.stream()
                .filter(m -> m.kind == HLnbSymbolScanner.SymbolKind.METHOD && m.name.equals("add"))
                .findFirst().get();
        assertEquals("int", add.returnType);
        assertEquals(2, add.params.size());
        assertEquals("a", add.params.get(0).name);
        assertEquals("int", add.params.get(0).typeName);

        int caret = code.indexOf("f.add") + 2;
        HLnbSymbolScanner.Symbol f = scan.findVisibleSymbol("f", caret);
        assertNotNull(f);
        assertEquals("Foo", f.typeName);
        HLnbSymbolScanner.Symbol total = scan.findVisibleSymbol("total", caret);
        assertNotNull(total);
        assertEquals("int", total.typeName);
        HLnbSymbolScanner.Symbol args = scan.findVisibleSymbol("args", caret);
        assertNotNull(args);
        assertEquals("String[]", args.typeName);
        assertEquals("java.util.List", scan.directImports.get("List"));
        assertEquals("com.example", scan.packageName);
    }

    @Test
    public void toleratesIncompleteSource() {
        HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(
                "fun void main(String[] args){\n  int count=3;\n  String s=\"x\";\n  s.");
        assertNotNull(scan);
        assertFalse(scan.tokens.isEmpty());
    }

    @Test
    public void scansTheTypeDeclarationsOfStandardDialectV1() {
        String code = ""
                + "def package com.example.demo;\n"
                + "@interface type Shape { fun Double area(); }\n"
                + "@enum type Unit { CM, M }\n"
                + "@record type Point(Int x, Int y);\n"
                + "type Square(Double side) : Shape { fun Double area() -> side * side; }\n"
                + "type Names = java.util.List<String>;\n"
                + "fun Void main(String[] args) {\n"
                + "    var String type = \"t\";\n"
                + "}\n";
        HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(code);
        assertEquals("interface", scan.findType("Shape").kind);
        assertEquals("enum", scan.findType("Unit").kind);
        assertEquals("record", scan.findType("Point").kind);
        assertEquals("class", scan.findType("Square").kind);
        assertNull(scan.findType("Names"), "an alias is not a class");
        assertNull(scan.findType("t"), "`type` as a variable name is not a declaration");
        assertEquals("com.example.demo", scan.packageName);
    }
}
