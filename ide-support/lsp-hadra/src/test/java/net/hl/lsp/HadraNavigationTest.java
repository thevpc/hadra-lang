package net.hl.lsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import net.hl.lsp.api.CallEdge;
import net.hl.lsp.api.CallItem;
import net.hl.lsp.api.FoldingRangeInfo;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HadraNavigationTest {

    private static final HadraFormatSupport SUPPORT = new HadraFormatSupport();

    @BeforeAll
    static void initNuts() {
        Nuts.require("--offline", "--skip-welcome", "--!progress", "--color=never", "--yes",
                "--!init-platforms", "--!init-scripts", "--!init-launchers", "--!switch",
                "--desktop-launcher=unsupported", "--menu-launcher=unsupported", "--user-launcher=unsupported");
    }

    private static final String SHAPE = "def package com.ex;\n\n@interface type Shape {\n    fun Int area();\n}\n";
    private static final String SQUARE = "def package com.ex;\n\ntype Square(Int s) : Shape {\n    fun Int area() -> s * s;\n}\n";
    private static final String OTHER = "def package com.ex;\n\ntype Other() {\n    fun Int area() -> 0;\n}\n";
    private static final String TOTAL = "def package com.ex;\n\nfun Int total(Shape sh) -> sh.area();\n\nfun Int twice(Shape sh) -> total(sh) * 2;\n";
    private static final String USE = "def package com.other;\n\nimport com.ex.Square;\n\nfun Void main(String[] args) {\n    Square q = Square(2);\n    println(q.area());\n}\n";

    private static final class Project {
        final Path dir;

        Project(Path dir) throws Exception {
            this.dir = dir;
            Files.writeString(dir.resolve("module.hl"), "def module \"com.ex:core#1.0\" {\n}\n");
            Files.createDirectories(dir.resolve("src/main/hl/com/ex"));
            Files.createDirectories(dir.resolve("src/main/hl/com/other"));
        }

        TextDocument write(String rel, String text) throws Exception {
            Path f = dir.resolve("src/main/hl").resolve(rel);
            Files.writeString(f, text);
            return new TextDocument(f.toUri().toString(), "hl", 1, text);
        }

        TextDocument[] shapes() throws Exception {
            return new TextDocument[]{write("com/ex/Shape.hl", SHAPE), write("com/ex/Square.hl", SQUARE),
                    write("com/ex/Other.hl", OTHER), write("com/ex/Total.hl", TOTAL), write("com/other/Use.hl", USE)};
        }
    }

    private static Position at(String text, String needle, int delta) {
        int offset = text.indexOf(needle);
        if (offset < 0) {
            throw new IllegalArgumentException("not found: " + needle);
        }
        return new TextDocument("file:///x", "hl", 0, text).positionAt(offset + delta);
    }

    private static String applied(WorkspaceEdit edit, TextDocument doc) {
        List<TextEdit> edits = edit.changes().get(doc.uri());
        if (edits == null) {
            return doc.text();
        }
        List<TextEdit> sorted = new ArrayList<>(edits);
        sorted.sort(Comparator.comparingInt((TextEdit e) -> doc.offsetAt(e.range().start())).reversed());
        StringBuilder sb = new StringBuilder(doc.text());
        for (TextEdit e : sorted) {
            sb.replace(doc.offsetAt(e.range().start()), doc.offsetAt(e.range().end()), e.newText());
        }
        return sb.toString();
    }

    private static List<String> files(List<Location> locations) {
        return locations.stream().map(l -> l.uri().substring(l.uri().lastIndexOf('/') + 1)).sorted().toList();
    }

    @Test
    void foldingCoversBlocksCommentsAndImportGroups() {
        String text = "def package a;\n\nimport x.A;\nimport x.B;\n\n/* one\n   two */\ntype C() {\n    fun Void m() {\n        1;\n        2;\n    }\n    fun Void n() { }\n}\n";
        TextDocument doc = new TextDocument("file:///x.hl", "hl", 1, text);
        List<FoldingRangeInfo> ranges = SUPPORT.foldingRanges(doc);
        assertTrue(ranges.contains(new FoldingRangeInfo(2, 3, "imports")), ranges.toString());
        assertTrue(ranges.contains(new FoldingRangeInfo(5, 6, "comment")), ranges.toString());
        assertTrue(ranges.contains(new FoldingRangeInfo(7, 12, "region")), "class body: " + ranges);
        assertTrue(ranges.contains(new FoldingRangeInfo(8, 10, "region")), "method body: " + ranges);
        assertEquals(4, ranges.size(), "single-line braces are not folds: " + ranges);
    }

    @Test
    void implementationsOfTypesAndMethodsFollowTheHierarchy(@TempDir Path dir) throws Exception {
        TextDocument[] d = new Project(dir).shapes();
        TextDocument shape = d[0];
        TextDocument total = d[3];
        assertEquals(List.of("Square.hl"), files(SUPPORT.implementations(shape, at(SHAPE, "Shape", 0))));
        assertEquals(List.of("Square.hl"), files(SUPPORT.implementations(shape, at(SHAPE, "area", 0))),
                "Other.area is unrelated");
        assertEquals(List.of("Square.hl"), files(SUPPORT.implementations(total, at(TOTAL, "area", 0))),
                "from a call through the interface");
        assertTrue(SUPPORT.implementations(d[1], at(SQUARE, "area", 0)).isEmpty(), "nothing below Square.area");
    }

    @Test
    void typeDefinitionOfVariablesParametersAndMethodResults(@TempDir Path dir) throws Exception {
        TextDocument[] d = new Project(dir).shapes();
        TextDocument use = d[4];
        List<Location> q = SUPPORT.typeDefinitions(use, at(USE, "q.area", 0));
        assertEquals(List.of("Square.hl"), files(q));
        assertEquals(2, q.get(0).range().start().line());
        assertEquals(List.of("Shape.hl"), files(SUPPORT.typeDefinitions(d[3], at(TOTAL, "sh)", 0))));
        assertTrue(SUPPORT.typeDefinitions(use, at(USE, "println", 0)).isEmpty(), "library function");
    }

    @Test
    void callHierarchyListsCallersAndCallees(@TempDir Path dir) throws Exception {
        TextDocument[] d = new Project(dir).shapes();
        TextDocument shape = d[0];
        List<CallItem> prepared = SUPPORT.prepareCallHierarchy(shape, at(SHAPE, "area", 0));
        assertEquals(1, prepared.size());
        assertEquals("area", prepared.get(0).name());
        assertEquals("Shape", prepared.get(0).detail());

        List<CallEdge> incoming = SUPPORT.incomingCalls(shape, prepared.get(0));
        List<String> callers = incoming.stream().map(e -> e.peer().name()).sorted().toList();
        assertEquals(List.of("main", "total"), callers, "main calls Square.area, an override of Shape.area");
        assertEquals(1, incoming.stream().filter(e -> e.peer().name().equals("total")).findFirst().orElseThrow()
                .ranges().size());

        CallItem twice = SUPPORT.prepareCallHierarchy(d[3], at(TOTAL, "twice", 0)).get(0);
        List<CallEdge> outgoing = SUPPORT.outgoingCalls(d[3], twice);
        assertEquals(List.of("total"), outgoing.stream().map(e -> e.peer().name()).toList());
        CallItem total = SUPPORT.prepareCallHierarchy(d[3], at(TOTAL, "total", 0)).get(0);
        assertEquals(List.of("area"), SUPPORT.outgoingCalls(d[3], total).stream().map(e -> e.peer().name()).toList());
        assertTrue(SUPPORT.prepareCallHierarchy(d[4], at(USE, "println", 0)).isEmpty(), "library function");
    }

    @Test
    void renamingAFileRenamesItsTypeAndUses(@TempDir Path dir) throws Exception {
        TextDocument[] d = new Project(dir).shapes();
        String old = d[1].uri();
        String moved = old.replace("Square.hl", "Rect.hl");
        WorkspaceEdit edit = SUPPORT.willRenameFiles(Map.of(old, moved), List.of());
        assertNotNull(edit);
        assertTrue(edit.fileRenames().isEmpty(), "the client moves the file itself");
        assertEquals(SQUARE.replace("type Square", "type Rect"), applied(edit, d[1]));
        assertEquals(USE.replace("com.ex.Square", "com.ex.Rect").replace("Square q = Square(2)", "Rect q = Rect(2)"),
                applied(edit, d[4]));
        // not a valid type name: leave everything alone
        WorkspaceEdit none = SUPPORT.willRenameFiles(Map.of(old, old.replace("Square.hl", "my-file.hl")), List.of());
        assertTrue(none.changes().isEmpty());
    }

    @Test
    void movingAFileToAnotherDirectoryUpdatesPackageAndQualifiedUses(@TempDir Path dir) throws Exception {
        TextDocument[] d = new Project(dir).shapes();
        String old = d[1].uri();
        String moved = old.replace("/com/ex/Square.hl", "/com/core/Square.hl");
        WorkspaceEdit edit = SUPPORT.willRenameFiles(Map.of(old, moved), List.of());
        assertEquals(SQUARE.replace("def package com.ex;", "def package com.core;"), applied(edit, d[1]));
        assertEquals(USE.replace("com.ex.Square", "com.core.Square"), applied(edit, d[4]));
        assertNull(SUPPORT.willRenameFiles(Map.of(old, "file:///elsewhere/Square.hl"), List.of())
                .changes().get(old), "outside a source root: package unknown");
    }

    @Test
    void serverAdvertisesTheNavigationCapabilities() throws Exception {
        org.eclipse.lsp4j.ServerCapabilities caps = new HadraLspServer("test")
                .initialize(new org.eclipse.lsp4j.InitializeParams()).get().getCapabilities();
        assertTrue(caps.getFoldingRangeProvider().getLeft());
        assertTrue(caps.getImplementationProvider().getLeft());
        assertTrue(caps.getTypeDefinitionProvider().getLeft());
        assertTrue(caps.getCallHierarchyProvider().getLeft());
        assertEquals("**/*.hl", caps.getWorkspace().getFileOperations().getWillRename().getFilters().get(0)
                .getPattern().getGlob());
    }
}
