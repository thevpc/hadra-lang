package net.hl.lsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import net.hl.lsp.api.Position;
import net.hl.lsp.api.PrepareRename;
import net.hl.lsp.api.RenameException;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HadraRenameTest {

    private static final HadraFormatSupport SUPPORT = new HadraFormatSupport();

    @BeforeAll
    static void initNuts() {
        Nuts.require("--offline", "--skip-welcome", "--!progress", "--color=never", "--yes",
                "--!init-platforms", "--!init-scripts", "--!init-launchers", "--!switch",
                "--desktop-launcher=unsupported", "--menu-launcher=unsupported", "--user-launcher=unsupported");
    }

    private static final String FOO = """
            def package com.ex;

            type Foo(Int x, String name) {
                Int count = 0;
                fun Int get() -> x;
                fun Int get(Int d) -> x + d;
                fun Void run() { Int loc = count; println(loc + x); }
            }
            """;

    private static final String USE = """
            def package com.other;

            import com.ex.Foo;

            fun Void main(String[] args) {
                Foo f = Foo(1, "a");
                println(f.get() + f.get(2) + f.count + f.x);
            }
            """;

    /** A module with Foo.hl and Use.hl on disk. */
    private static final class Project {
        final Path foo;
        final Path use;
        final TextDocument fooDoc;
        final TextDocument useDoc;

        Project(Path dir) throws Exception {
            Files.writeString(dir.resolve("module.hl"), "def module \"com.ex:core#1.0\" {\n}\n");
            foo = dir.resolve("src/main/hl/com/ex/Foo.hl");
            use = dir.resolve("src/main/hl/com/other/Use.hl");
            Files.createDirectories(foo.getParent());
            Files.createDirectories(use.getParent());
            Files.writeString(foo, FOO);
            Files.writeString(use, USE);
            fooDoc = new TextDocument(foo.toUri().toString(), "hl", 1, FOO);
            useDoc = new TextDocument(use.toUri().toString(), "hl", 1, USE);
        }
    }

    private static Position at(String text, String needle) {
        return at(text, needle, 0);
    }

    /** Position of the {@code delta}-th char of the first occurrence of needle. */
    private static Position at(String text, String needle, int delta) {
        int offset = text.indexOf(needle);
        if (offset < 0) {
            throw new IllegalArgumentException("not found: " + needle);
        }
        return new TextDocument("file:///x", "hl", 0, text).positionAt(offset + delta);
    }

    private static String apply(String text, List<TextEdit> edits) {
        TextDocument doc = new TextDocument("file:///x", "hl", 0, text);
        List<TextEdit> sorted = new ArrayList<>(edits);
        sorted.sort(Comparator.comparingInt((TextEdit e) -> doc.offsetAt(e.range().start())).reversed());
        StringBuilder sb = new StringBuilder(text);
        for (TextEdit e : sorted) {
            sb.replace(doc.offsetAt(e.range().start()), doc.offsetAt(e.range().end()), e.newText());
        }
        return sb.toString();
    }

    private static String applied(WorkspaceEdit edit, TextDocument doc) {
        List<TextEdit> edits = edit.changes().get(doc.uri());
        return edits == null ? doc.text() : apply(doc.text(), edits);
    }

    private static void assertRefused(String code, Runnable call) {
        RenameException e = assertThrows(RenameException.class, call::run);
        assertEquals(code, e.code());
    }

    @Test
    void typeRenameCoversPrimaryConstructorImportsUsesAndFile(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        // started from the declaration, and from a use in another file: same result
        WorkspaceEdit fromDecl = SUPPORT.rename(p.fooDoc, at(FOO, "Foo"), "Bar");
        WorkspaceEdit fromUse = SUPPORT.rename(p.useDoc, at(USE, "Foo f"), "Bar");
        WorkspaceEdit fromCtorCall = SUPPORT.rename(p.useDoc, at(USE, "Foo(1"), "Bar");
        for (WorkspaceEdit edit : List.of(fromDecl, fromUse, fromCtorCall)) {
            assertNotNull(edit);
            assertEquals(FOO.replace("type Foo(", "type Bar("), applied(edit, p.fooDoc));
            assertEquals(USE.replace("com.ex.Foo", "com.ex.Bar").replace("Foo f = Foo(", "Bar f = Bar("),
                    applied(edit, p.useDoc));
            assertEquals(Map.of(p.fooDoc.uri(), p.foo.getParent().resolve("Bar.hl").toUri().toString()),
                    edit.fileRenames());
        }
    }

    @Test
    void typeRenameKeepsFileWhenNotNamedAfterType(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        Path other = p.foo.resolveSibling("Misc.hl");
        String text = "def package com.ex;\n\ntype Helper() {\n}\n";
        Files.writeString(other, text);
        TextDocument doc = new TextDocument(other.toUri().toString(), "hl", 1, text);
        WorkspaceEdit edit = SUPPORT.rename(doc, at(text, "Helper"), "Aide");
        assertNotNull(edit);
        assertTrue(edit.fileRenames().isEmpty());
        assertEquals(text.replace("Helper", "Aide"), applied(edit, doc));
    }

    @Test
    void typeRenameRefusesClashes(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        Files.writeString(p.foo.resolveSibling("Bar.hl"), "def package com.ex;\n\ntype Bar() {\n}\n");
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(p.fooDoc, at(FOO, "Foo"), "Bar"));
        assertRefused("HL-E-RENAME-INVALID-NAME", () -> SUPPORT.rename(p.fooDoc, at(FOO, "Foo"), "int"));
    }

    @Test
    void fieldRenameCoversConstructorParameterAndOtherFiles(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        for (WorkspaceEdit edit : List.of(
                SUPPORT.rename(p.fooDoc, at(FOO, "x, String"), "px"),
                SUPPORT.rename(p.fooDoc, at(FOO, "x + d"), "px"),
                SUPPORT.rename(p.useDoc, at(USE, "f.x", 2), "px"))) {
            assertNotNull(edit);
            assertEquals(FOO.replace("Int x,", "Int px,").replace("-> x;", "-> px;")
                    .replace("-> x + d", "-> px + d").replace("+ x)", "+ px)"), applied(edit, p.fooDoc));
            assertEquals(USE.replace("f.x)", "f.px)"), applied(edit, p.useDoc));
            assertTrue(edit.fileRenames().isEmpty());
        }
        // a plain field declared in the body
        WorkspaceEdit count = SUPPORT.rename(p.useDoc, at(USE, "f.count", 2), "total");
        assertEquals(FOO.replace("count", "total"), applied(count, p.fooDoc));
        assertEquals(USE.replace("f.count", "f.total"), applied(count, p.useDoc));
    }

    @Test
    void fieldRenameRefusesClash(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(p.fooDoc, at(FOO, "count ="), "name"));
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(p.useDoc, at(USE, "f.x", 2), "count"));
    }

    @Test
    void overloadedMethodRenamesOnlySelectedOverload(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        WorkspaceEdit zeroArg = SUPPORT.rename(p.useDoc, at(USE, "get()", 0), "fetch");
        assertNotNull(zeroArg);
        assertEquals(FOO.replace("fun Int get()", "fun Int fetch()"), applied(zeroArg, p.fooDoc));
        assertEquals(USE.replace("f.get()", "f.fetch()"), applied(zeroArg, p.useDoc));

        WorkspaceEdit oneArg = SUPPORT.rename(p.fooDoc, at(FOO, "get(Int d)"), "fetch");
        assertEquals(FOO.replace("fun Int get(Int d)", "fun Int fetch(Int d)"), applied(oneArg, p.fooDoc));
        assertEquals(USE.replace("f.get(2)", "f.fetch(2)"), applied(oneArg, p.useDoc));
    }

    @Test
    void methodRenameRefusesSameArityClash(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        // get() -> run() clashes (same arity); get(Int) -> run does not
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(p.fooDoc, at(FOO, "get()"), "run"));
        assertNotNull(SUPPORT.rename(p.fooDoc, at(FOO, "get(Int d)"), "run"));
    }

    @Test
    void localAndParameterRenameStayInTheirScope() {
        String text = """
                fun Int add(Int a, Int b) {
                    Int sum = a + b;
                    return sum;
                }
                fun Int twice(Int a) {
                    Int sum = a * 2;
                    return sum;
                }
                """;
        TextDocument doc = new TextDocument("file:///tmp/hadra-test/locals.hl", "hl", 1, text);
        WorkspaceEdit local = SUPPORT.rename(doc, at(text, "sum ="), "total");
        assertNotNull(local);
        assertEquals(text.replaceFirst("sum = a \\+ b", "total = a + b")
                .replaceFirst("return sum", "return total"), applied(local, doc));

        WorkspaceEdit param = SUPPORT.rename(doc, at(text, "a, Int b"), "left");
        assertEquals(text.replaceFirst("Int a,", "Int left,").replaceFirst("= a \\+", "= left +"),
                applied(param, doc));

        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(doc, at(text, "sum ="), "b"));
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(doc, at(text, "a, Int b"), "b"));
    }

    @Test
    void topLevelFunctionRenamesAcrossFiles(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        WorkspaceEdit edit = SUPPORT.rename(p.useDoc, at(USE, "main"), "start");
        assertNotNull(edit);
        assertEquals(USE.replace("fun Void main", "fun Void start"), applied(edit, p.useDoc));
    }

    @Test
    void packageRenameUpdatesDeclarationsImportsAndMovesFiles(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        // cursor on "ex" in `def package com.ex;`
        WorkspaceEdit edit = SUPPORT.rename(p.fooDoc, at(FOO, "ex;"), "core");
        assertNotNull(edit);
        assertEquals(FOO.replace("def package com.ex;", "def package com.core;"), applied(edit, p.fooDoc));
        assertEquals(USE.replace("com.ex.Foo", "com.core.Foo"), applied(edit, p.useDoc));
        assertEquals(Map.of(p.fooDoc.uri(), p.foo.getParent().resolveSibling("core").resolve("Foo.hl")
                .toUri().toString()), edit.fileRenames());

        // started from an import, Foo itself is not a package segment
        WorkspaceEdit fromImport = SUPPORT.rename(p.useDoc, at(USE, "ex.Foo"), "core");
        assertEquals(edit.changes(), fromImport.changes());
        PrepareRename prep = SUPPORT.prepareRename(p.useDoc, at(USE, "ex.Foo"));
        assertEquals("ex", prep.placeholder());
        // comments and strings are untouched
        String commented = "def package com.ex;\n// com.ex stays\ntype Z() { String s = \"com.ex\"; }\n";
        TextDocument z = new TextDocument(p.foo.resolveSibling("Z.hl").toUri().toString(), "hl", 1, commented);
        WorkspaceEdit zEdit = SUPPORT.rename(z, at(commented, "ex;"), "core");
        assertEquals(commented.replaceFirst("def package com.ex;", "def package com.core;"), applied(zEdit, z));
    }

    @Test
    void packageRenameRefusesWhenTargetFileExists(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        Path clash = p.foo.getParent().resolveSibling("core").resolve("Foo.hl");
        Files.createDirectories(clash.getParent());
        Files.writeString(clash, "def package com.core;\n\ntype Foo() {\n}\n");
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(p.fooDoc, at(FOO, "ex;"), "core"));
    }

    @Test
    void prepareRenameRejectsKeywordsLibrarySymbolsAndNonProjectFiles(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        PrepareRename type = SUPPORT.prepareRename(p.useDoc, at(USE, "Foo f"));
        assertNotNull(type);
        assertEquals("Foo", type.placeholder());
        assertEquals("Foo", USE.substring(p.useDoc.offsetAt(type.range().start()),
                p.useDoc.offsetAt(type.range().end())));

        assertNull(SUPPORT.prepareRename(p.useDoc, at(USE, "fun Void")), "keyword");
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.prepareRename(p.useDoc, at(USE, "println")));
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.prepareRename(p.useDoc, at(USE, "String")));

        TextDocument module = new TextDocument(dir.resolve("module.hl").toUri().toString(), "hl", 1,
                "def module \"com.ex:core#1.0\" {\n}\n");
        assertRefused("HL-E-RENAME-OUTSIDE-PROJECT", () -> SUPPORT.prepareRename(module, Position.of(0, 5)));
        TextDocument virtual = new TextDocument("untitled:Foo.hl", "hl", 1, FOO);
        assertRefused("HL-E-RENAME-OUTSIDE-PROJECT", () -> SUPPORT.prepareRename(virtual, at(FOO, "Foo")));
        Path built = dir.resolve("target/gen/Gen.hl");
        Files.createDirectories(built.getParent());
        TextDocument generated = new TextDocument(built.toUri().toString(), "hl", 1, FOO);
        assertRefused("HL-E-RENAME-OUTSIDE-PROJECT", () -> SUPPORT.prepareRename(generated, at(FOO, "Foo")));
    }

    @Test
    void serverAdvertisesPrepareRenameAndReturnsFileRenameAsDocumentChanges(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        HadraLspServer server = new HadraLspServer("test");
        org.eclipse.lsp4j.InitializeResult init = server.initialize(new org.eclipse.lsp4j.InitializeParams()).get();
        assertTrue(init.getCapabilities().getRenameProvider().getRight().getPrepareProvider());

        org.eclipse.lsp4j.TextDocumentItem item = new org.eclipse.lsp4j.TextDocumentItem(
                p.fooDoc.uri(), "hl", 1, FOO);
        server.didOpen(new org.eclipse.lsp4j.DidOpenTextDocumentParams(item));
        org.eclipse.lsp4j.TextDocumentIdentifier id = new org.eclipse.lsp4j.TextDocumentIdentifier(p.fooDoc.uri());
        Position foo = at(FOO, "Foo");
        org.eclipse.lsp4j.Position lspFoo = new org.eclipse.lsp4j.Position(foo.line(), foo.character());

        var prepared = server.prepareRename(new org.eclipse.lsp4j.PrepareRenameParams(id, lspFoo)).get();
        assertEquals("Foo", prepared.getSecond().getPlaceholder());

        org.eclipse.lsp4j.WorkspaceEdit edit = server.rename(
                new org.eclipse.lsp4j.RenameParams(id, lspFoo, "Bar")).get();
        assertEquals(3, edit.getDocumentChanges().size(), "two text documents + one file rename");
        var rename = edit.getDocumentChanges().stream().filter(e -> e.isRight()).findFirst().orElseThrow();
        assertEquals(p.fooDoc.uri(), ((org.eclipse.lsp4j.RenameFile) rename.getRight()).getOldUri());

        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> server.rename(new org.eclipse.lsp4j.RenameParams(id, lspFoo, "class")).get());
        var error = ((org.eclipse.lsp4j.jsonrpc.ResponseErrorException) failure.getCause()).getResponseError();
        assertTrue(error.getMessage().startsWith("HL-E-RENAME-INVALID-NAME"), error.getMessage());
    }

    @Test
    void namedConstructorArgumentsAndNamedParametersAreRenamed(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String use = """
                def package com.other;

                import com.ex.Foo;

                fun Void main(String[] args) {
                    Foo f = Foo(x = 1, name = "a");
                    println(scale(v = 2, k = 3));
                }

                fun Int scale(Int v, Int k) -> v * k;
                """;
        Files.writeString(p.use, use);
        TextDocument useDoc = new TextDocument(p.use.toUri().toString(), "hl", 1, use);
        // the current compiler front end does not accept named arguments yet (grammar §Argument), so
        // the call sites are rewritten from the source text and diagnostics are not asserted here

        WorkspaceEdit field = SUPPORT.rename(p.fooDoc, at(FOO, "x, String"), "px");
        assertEquals(use.replace("x = 1", "px = 1"), applied(field, useDoc));

        WorkspaceEdit param = SUPPORT.rename(useDoc, at(use, "v, Int k"), "value");
        assertEquals(use.replace("v = 2", "value = 2").replace("(Int v,", "(Int value,")
                .replace("-> v *", "-> value *"), applied(param, useDoc));
        // `a == b` style arguments are not named arguments
        assertEquals(List.of(), HadraRename.namedArguments("f(a == 1, (b = 2))", 1, "a"));
        assertEquals(1, HadraRename.namedArguments("f(a = 1, g(a = 2))", 1, "a").size());
    }

    @Test
    void methodRenameFollowsOverridesAndImplementations(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String shape = "def package com.ex;\n\n@interface type Shape {\n    fun Int area();\n}\n";
        String square = "def package com.ex;\n\ntype Square(Int s) : Shape {\n    fun Int area() -> s * s;\n}\n";
        String other = "def package com.ex;\n\ntype Other() {\n    fun Int area() -> 0;\n}\n";
        String main = "def package com.ex;\n\nfun Int total(Shape sh) -> sh.area();\n";
        Path shapeF = p.foo.resolveSibling("Shape.hl");
        Path squareF = p.foo.resolveSibling("Square.hl");
        Path otherF = p.foo.resolveSibling("Other.hl");
        Path mainF = p.foo.resolveSibling("Total.hl");
        Files.writeString(shapeF, shape);
        Files.writeString(squareF, square);
        Files.writeString(otherF, other);
        Files.writeString(mainF, main);
        TextDocument shapeDoc = new TextDocument(shapeF.toUri().toString(), "hl", 1, shape);
        TextDocument squareDoc = new TextDocument(squareF.toUri().toString(), "hl", 1, square);
        TextDocument otherDoc = new TextDocument(otherF.toUri().toString(), "hl", 1, other);
        TextDocument mainDoc = new TextDocument(mainF.toUri().toString(), "hl", 1, main);
        assertTrue(SUPPORT.diagnose(squareDoc).isEmpty(), "diagnostics: " + SUPPORT.diagnose(squareDoc));

        // from the implementation, from the interface and from a call: same edit
        for (WorkspaceEdit edit : List.of(
                SUPPORT.rename(squareDoc, at(square, "area"), "surface"),
                SUPPORT.rename(shapeDoc, at(shape, "area"), "surface"),
                SUPPORT.rename(mainDoc, at(main, "area"), "surface"))) {
            assertNotNull(edit);
            assertEquals(shape.replace("area", "surface"), applied(edit, shapeDoc));
            assertEquals(square.replace("area", "surface"), applied(edit, squareDoc));
            assertEquals(main.replace("area", "surface"), applied(edit, mainDoc));
            assertEquals(other, applied(edit, otherDoc), "unrelated type keeps its method");
        }
    }

    @Test
    void methodRenameRefusesToBreakLibraryOverride(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.ex;\n\nimport java.lang.Runnable;\n\ntype Job() : Runnable {\n"
                + "    fun Void run() { }\n}\n";
        Path f = p.foo.resolveSibling("Job.hl");
        Files.writeString(f, text);
        TextDocument doc = new TextDocument(f.toUri().toString(), "hl", 1, text);
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.rename(doc, at(text, "run"), "execute"));
    }

    @Test
    void localRenameChecksShadowingAndCaptureButAllowsSequentialScopes(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = """
                def package com.ex;

                type Box(Int total) {
                    fun Int sum(Int a) {
                        Int local = a + total;
                        return local;
                    }
                    fun Int twice(Int a) {
                        for (Int i = 0; i < 2; i++) { println(i); }
                        for (Int j = 0; j < 2; j++) { println(j); }
                        return a * Box.class.hashCode();
                    }
                }
                """;
        Path boxFile = p.foo.resolveSibling("Box.hl");
        Files.writeString(boxFile, text);
        TextDocument doc = new TextDocument(boxFile.toUri().toString(), "hl", 1, text);
        // would capture the field used in the same method
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(doc, at(text, "local ="), "total"));
        // would capture the type name used as a qualifier
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(doc, at(text, "a * Box"), "Box"));
        // `i` and `j` live in sequential blocks: renaming j to i is legal
        assertNotNull(SUPPORT.rename(doc, at(text, "j = 0"), "i"));
        // parameter of another method with the same name does not clash
        assertNotNull(SUPPORT.rename(doc, at(text, "a + total"), "b"));
    }

    @Test
    void openEditorBuffersTakePrecedenceOverFilesOnDisk(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String unsaved = USE.replace("println(", "println(f.get() + ");
        HadraProjectState.documentOpened(new TextDocument(p.use.toUri().toString(), "hl", 2, unsaved));
        try {
            WorkspaceEdit edit = SUPPORT.rename(p.fooDoc, at(FOO, "count ="), "total");
            assertEquals(unsaved.replace("f.count", "f.total"), applied(edit, new TextDocument(
                    p.use.toUri().toString(), "hl", 2, unsaved)));
        } finally {
            HadraProjectState.documentClosed(p.use.toUri().toString());
        }
    }

    @Test
    void receiverTypesAreFollowedThroughCallsFieldsAndConstructors(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String shape = "def package com.ex;\n\n@interface type Shape {\n    fun Int area();\n}\n";
        String square = "def package com.ex;\n\ntype Square(Int s) : Shape {\n    fun Int area() -> s * s;\n}\n";
        String other = "def package com.ex;\n\ntype Other() {\n    fun Int area() -> 0;\n}\n";
        String maker = "def package com.ex;\n\ntype Maker(Shape held, Other o) {\n    fun Shape make() -> Square(2);\n}\n";
        String main = "def package com.ex;\n\nfun Int a(Maker mk) -> mk.make().area();\n"
                + "fun Int b(Maker mk) -> mk.held.area();\n"
                + "fun Int c(Maker mk) -> mk.o.area();\n"
                + "fun Int d() -> Square(3).area();\n";
        Path[] files = {p.foo.resolveSibling("Shape.hl"), p.foo.resolveSibling("Square.hl"),
                p.foo.resolveSibling("Other.hl"), p.foo.resolveSibling("Maker.hl"), p.foo.resolveSibling("Calls.hl")};
        String[] texts = {shape, square, other, maker, main};
        TextDocument[] docs = new TextDocument[5];
        for (int i = 0; i < 5; i++) {
            Files.writeString(files[i], texts[i]);
            docs[i] = new TextDocument(files[i].toUri().toString(), "hl", 1, texts[i]);
        }
        WorkspaceEdit edit = SUPPORT.rename(docs[0], at(shape, "area"), "surface");
        assertEquals(shape.replace("area", "surface"), applied(edit, docs[0]));
        assertEquals(square.replace("area", "surface"), applied(edit, docs[1]));
        assertEquals(other, applied(edit, docs[2]));
        assertEquals(main.replace("mk.make().area()", "mk.make().surface()")
                .replace("mk.held.area()", "mk.held.surface()")
                .replace("Square(3).area()", "Square(3).surface()"), applied(edit, docs[4]));
    }

    @Test
    void localScopeEndsAtItsBlock(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = """
                def package com.ex;

                fun Int f(Int p) {
                    Int outer = 1;
                    println(outer);
                    if (p > 0) {
                        Int inner = 2;
                        println(inner);
                    }
                    if (p < 0) {
                        Int later = 3;
                        println(later);
                    }
                    return p;
                }
                """;
        Path f = p.foo.resolveSibling("Scopes.hl");
        Files.writeString(f, text);
        TextDocument doc = new TextDocument(f.toUri().toString(), "hl", 1, text);
        // `outer` is still in scope in the block even though it is not used after it
        assertRefused("HL-E-RENAME-CLASH", () -> SUPPORT.rename(doc, at(text, "inner ="), "outer"));
        // `later` lives in a different block
        assertNotNull(SUPPORT.rename(doc, at(text, "inner ="), "later"));
        assertNotNull(SUPPORT.rename(doc, at(text, "later ="), "inner"));
    }

    @Test
    void compilerAttributesCallsToTheReceiversMethodAndOverload(@TempDir Path dir) throws Exception {
        // plain references (no rename heuristics): the compiler front end itself must pick the right symbol
        Project p = new Project(dir);
        String shape = "def package com.ex;\n\n@interface type Shape {\n    fun Int area();\n}\n";
        String other = "def package com.ex;\n\ntype Other() {\n    fun Int area() -> 0;\n}\n";
        String main = "def package com.ex;\n\nfun Int total(Shape sh) -> sh.area();\n";
        Path shapeF = p.foo.resolveSibling("Shape.hl");
        Files.writeString(shapeF, shape);
        Files.writeString(p.foo.resolveSibling("Other.hl"), other);
        Files.writeString(p.foo.resolveSibling("Total.hl"), main);
        TextDocument shapeDoc = new TextDocument(shapeF.toUri().toString(), "hl", 1, shape);
        assertEquals(2, SUPPORT.references(shapeDoc, at(shape, "area"), true).size(),
                "declaration + the call through Shape");
        // overloads: get() and get(2) are attributed to their own declarations
        assertEquals(2, SUPPORT.references(p.fooDoc, at(FOO, "get()"), true).size());
        assertEquals(2, SUPPORT.references(p.fooDoc, at(FOO, "get(Int d)"), true).size());
    }
}
