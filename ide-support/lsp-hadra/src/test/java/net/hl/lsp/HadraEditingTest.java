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

import net.hl.lsp.api.CodeActionItem;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.SignatureHelpResult;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HadraEditingTest {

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
            }
            """;

    private static final class Project {
        final Path dir;

        Project(Path dir) throws Exception {
            this.dir = dir;
            Files.writeString(dir.resolve("module.hl"), "def module \"com.ex:core#1.0\" {\n}\n");
            Files.createDirectories(dir.resolve("src/main/hl/com/ex"));
            Files.createDirectories(dir.resolve("src/main/hl/com/other"));
            write("com/ex/Foo.hl", FOO);
        }

        TextDocument write(String rel, String text) throws Exception {
            Path f = dir.resolve("src/main/hl").resolve(rel);
            Files.writeString(f, text);
            return new TextDocument(f.toUri().toString(), "hl", 1, text);
        }
    }

    private static Position at(String text, String needle, int delta) {
        int offset = text.indexOf(needle);
        if (offset < 0) {
            throw new IllegalArgumentException("not found: " + needle);
        }
        return new TextDocument("file:///x", "hl", 0, text).positionAt(offset + delta);
    }

    private static String apply(TextDocument doc, CodeActionItem item) {
        List<TextEdit> edits = new ArrayList<>(item.edit().changes().get(doc.uri()));
        edits.sort(Comparator.comparingInt((TextEdit e) -> doc.offsetAt(e.range().start())).reversed());
        StringBuilder sb = new StringBuilder(doc.text());
        for (TextEdit e : edits) {
            sb.replace(doc.offsetAt(e.range().start()), doc.offsetAt(e.range().end()), e.newText());
        }
        return sb.toString();
    }

    private static List<CodeActionItem> actionsAt(TextDocument doc, Position p) {
        return SUPPORT.codeActions(doc, new Range(p, p), null);
    }

    private static CodeActionItem titled(List<CodeActionItem> items, String title) {
        return items.stream().filter(i -> i.title().equals(title)).findFirst()
                .orElseThrow(() -> new AssertionError("no action '" + title + "' in "
                        + items.stream().map(CodeActionItem::title).toList()));
    }

    @Test
    void dialectErrorsGetTheirCodeAndTokenRangeAndAQuickFix(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.ex;\n\nfun Void m() {\n    int x = 1;\n}\n";
        TextDocument doc = p.write("com/ex/A.hl", text);
        List<Diagnostic> diagnostics = SUPPORT.diagnose(doc);
        Diagnostic primitive = diagnostics.stream().filter(d -> "HL-E-PRIMITIVE".equals(d.code())).findFirst()
                .orElseThrow(() -> new AssertionError(diagnostics.toString()));
        assertEquals(Range.of(3, 4, 3, 7), primitive.range());
        String fixed = apply(doc, titled(actionsAt(doc, Position.of(3, 5)), "Replace 'int' with 'Int'"));
        assertEquals(text.replace("int x", "Int x"), fixed);
        assertTrue(SUPPORT.diagnose(p.write("com/ex/A.hl", fixed)).isEmpty());
    }

    @Test
    void cStyleArrayDeclaratorIsMovedToTheType(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.ex;\n\nfun Void m() {\n    Int x[3];\n}\n";
        TextDocument doc = p.write("com/ex/A.hl", text);
        Diagnostic d = SUPPORT.diagnose(doc).stream().filter(x -> "HL-E-ARRAY-DECLARATOR".equals(x.code()))
                .findFirst().orElseThrow();
        assertEquals(3, d.range().start().line());
        assertEquals(text.replace("Int x[3]", "Int[3] x"),
                apply(doc, titled(actionsAt(doc, d.range().start()), "Move the dimensions to the type: Int[3] x")));
    }

    @Test
    void missingFunKeywordCanBeAdded(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.ex;\n\nVoid m() {\n}\n";
        TextDocument doc = p.write("com/ex/A.hl", text);
        String fixed = apply(doc, titled(actionsAt(doc, Position.of(2, 1)), "Add 'fun'"));
        assertEquals("def package com.ex;\n\nfun Void m() {\n}\n", fixed);
        assertTrue(SUPPORT.diagnose(p.write("com/ex/A.hl", fixed)).isEmpty());
    }

    @Test
    void unresolvedTypeOffersAnImportAndImportsAreInsertedInTheRightPlace(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nfun Void m() {\n    Path p = null;\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);
        assertEquals("def package com.other;\n\nimport java.nio.file.Path;\n\nfun Void m() {\n    Path p = null;\n}\n",
                apply(doc, titled(actionsAt(doc, Position.of(3, 5)), "Import java.nio.file.Path")));

        String withImports = "def package com.other;\n\nimport com.ex.Foo;\n\nfun Void m() {\n}\n";
        TextEdit after = HadraEditing.insertImport(new TextDocument("file:///x", "hl", 1, withImports), "java.util.List");
        assertEquals(Range.of(3, 0, 3, 0), after.range());
        assertEquals("import java.util.List;\n", after.newText());
        TextEdit top = HadraEditing.insertImport(new TextDocument("file:///x", "hl", 1, "fun Void m() {\n}\n"), "a.B");
        assertEquals(Range.of(0, 0, 0, 0), top.range());
        assertEquals("import a.B;\n\n", top.newText());
    }

    @Test
    void organizeImportsRemovesUnusedDuplicatesAndSorts(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nimport java.util.Map;\nimport com.ex.Foo;\nimport java.util.List;\n"
                + "import java.util.Map;\nimport java.io.*;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);
        CodeActionItem organize = titled(actionsAt(doc, Position.of(0, 0)), "Organize imports");
        assertEquals("source.organizeImports", organize.kind());
        assertEquals("def package com.other;\n\nimport com.ex.Foo;\nimport java.io.*;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n}\n",
                apply(doc, organize));
        // already organized: nothing to offer
        String clean = "def package com.other;\n\nimport com.ex.Foo;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n}\n";
        assertNull(HadraEditing.organizeImports(p.write("com/other/B.hl", clean)));
    }

    @Test
    void workspaceSymbolsSearchTheWholeProject(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\ntype FooBarBaz() {\n    fun Void run() {}\n}\n";
        TextDocument doc = p.write("com/other/FooBarBaz.hl", text);
        List<WorkspaceSymbolInfo> found = SUPPORT.workspaceSymbols("Foo", List.of(doc));
        assertTrue(found.stream().anyMatch(s -> s.name().equals("Foo") && s.kind() == SymbolKind.CLASS
                && s.location().uri().endsWith("com/ex/Foo.hl")), found.toString());
        assertTrue(found.stream().anyMatch(s -> s.name().equals("FooBarBaz")));
        assertEquals("Foo", found.get(0).name(), "shorter prefix match first");
        assertTrue(SUPPORT.workspaceSymbols("FBB", List.of(doc)).stream().anyMatch(s -> s.name().equals("FooBarBaz")),
                "camel-case initials");
        List<WorkspaceSymbolInfo> methods = SUPPORT.workspaceSymbols("get", List.of(doc));
        assertEquals(2, methods.stream().filter(s -> s.name().equals("get") && "Foo".equals(s.containerName())).count());
        assertTrue(SUPPORT.workspaceSymbols("zzzz", List.of(doc)).isEmpty());
    }

    @Test
    void workspaceSymbolsWorkFromAModuleDescriptor(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String moduleText = "def module \"com.ex:core#1.0\" {\n}\n";
        Path module = dir.resolve("module.hl");
        TextDocument moduleDoc = new TextDocument(module.toUri().toString(), "hl", 1, moduleText);
        List<WorkspaceSymbolInfo> found = SUPPORT.workspaceSymbols("Foo", List.of(moduleDoc));
        assertTrue(found.stream().anyMatch(s -> s.name().equals("Foo") && s.kind() == SymbolKind.CLASS),
                found.toString());
        List<WorkspaceSymbolInfo> methods = SUPPORT.workspaceSymbols("get", List.of(moduleDoc));
        assertTrue(methods.stream().anyMatch(s -> s.name().equals("get") && "Foo".equals(s.containerName())),
                methods.toString());
    }

    @Test
    void lspWorkspaceSymbolReturnsProjectSymbolsForAnOpenModule(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        HadraLspServer server = new HadraLspServer("test");
        String moduleUri = dir.resolve("module.hl").toUri().toString();
        server.didOpen(new org.eclipse.lsp4j.DidOpenTextDocumentParams(
                new org.eclipse.lsp4j.TextDocumentItem(moduleUri, "hl", 1,
                        "def module \"com.ex:core#1.0\" {\n}\n")));
        org.eclipse.lsp4j.jsonrpc.messages.Either<List<? extends org.eclipse.lsp4j.SymbolInformation>,
                List<? extends org.eclipse.lsp4j.WorkspaceSymbol>> result = server
                .symbol(new org.eclipse.lsp4j.WorkspaceSymbolParams("Foo")).get();
        assertTrue(result.isLeft());
        assertTrue(result.getLeft().stream().anyMatch(s -> s.getName().equals("Foo")
                && s.getKind() == org.eclipse.lsp4j.SymbolKind.Class), result.getLeft().toString());
        assertTrue(result.getLeft().stream().anyMatch(s -> s.getName().equals("Foo")
                && s.getLocation().getUri().endsWith("/com/ex/Foo.hl")), result.getLeft().toString());
    }

    @Test
    void signatureHelpListsOverloadsAndConstructorsWithActiveParameter(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nimport com.ex.Foo;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n"
                + "    println(f.get(2));\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);
        SignatureHelpResult ctor = SUPPORT.signatureHelp(doc, at(text, "\"a\"", 0));
        assertNotNull(ctor);
        assertEquals("Foo(Int x, String name)", ctor.signatures().get(0).label());
        assertEquals(1, ctor.activeParameter());
        assertEquals(List.of("Int x", "String name"), ctor.signatures().get(0).parameters());

        SignatureHelpResult get = SUPPORT.signatureHelp(doc, at(text, "2));", 0));
        assertNotNull(get);
        List<String> labels = get.signatures().stream().map(SignatureHelpResult.Signature::label).toList();
        assertTrue(labels.contains("get(Int d)") && labels.contains("get()"), labels.toString());
        assertEquals(0, get.activeParameter());
        assertTrue(get.signatures().get(get.activeSignature()).parameters().size() > 0, "an overload that takes the argument");

        assertNull(SUPPORT.signatureHelp(doc, at(text, "Foo f", 0)), "not inside a call");
        assertNull(SUPPORT.signatureHelp(doc, at(text, "m()", 2)), "a declaration is not a call");
    }

    @Test
    void documentHighlightMarksOccurrencesInTheFileOnly(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nimport com.ex.Foo;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n    println(f);\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);
        List<Range> marks = SUPPORT.documentHighlights(doc, at(text, "f = ", 0));
        assertEquals(2, marks.size(), marks.toString());
        assertTrue(marks.stream().allMatch(r -> r.start().line() >= 5));
    }

    @Test
    void oldStandardDialectSpellingsGetARewriteQuickFix(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String[][] cases = {
                {"OldClass.hl", "def package com.ex;\n\ntype class OldClass(Int x);\n",
                        "def package com.ex;\n\ntype OldClass(Int x);\n", "Rewrite 'type class' to 'type'"},
                {"OldIface.hl", "def package com.ex;\n\ntype interface OldIface { fun Int get(); }\n",
                        "def package com.ex;\n\n@interface type OldIface { fun Int get(); }\n",
                        "Rewrite 'type interface' to '@interface type'"},
                {"OldEnum.hl", "def package com.ex;\n\ntype enum OldEnum { A, B }\n",
                        "def package com.ex;\n\n@enum type OldEnum { A, B }\n",
                        "Rewrite 'type enum' to '@enum type'"},
                {"OldAlias.hl", "def package com.ex;\n\ntype alias OldAlias = Int;\n",
                        "def package com.ex;\n\ntype OldAlias = Int;\n", "Rewrite 'type alias' to 'type'"},
                {"OldPackage.hl", "package com.ex;\n\ntype OldPackage(Int x);\n",
                        "def package com.ex;\n\ntype OldPackage(Int x);\n", "Rewrite 'package' to 'def package'"},
                {"OldSyntaxUse.hl", "def package com.ex;\n\n@use syntax \"query\";\n",
                        "def package com.ex;\n\ndef syntax \"query\";\n",
                        "Rewrite '@use syntax' to 'def syntax'"},
        };
        for (String[] c : cases) {
            String text = c[1];
            TextDocument doc = p.write("com/ex/" + c[0], text);
            Diagnostic d = SUPPORT.diagnose(doc).stream().filter(x -> "HL-E-OLD-SYNTAX".equals(x.code()))
                    .findFirst().orElseThrow(() -> new AssertionError(c[0] + ": " + SUPPORT.diagnose(doc)));
            CodeActionItem action = titled(actionsAt(doc, d.range().start()), c[3]);
            assertEquals(c[2], apply(doc, action), c[0]);
            if (!c[0].equals("OldSyntaxUse.hl")) {
                assertTrue(SUPPORT.diagnose(p.write("com/ex/" + c[0], c[2])).isEmpty(),
                        c[0] + " after rewrite: " + SUPPORT.diagnose(p.write("com/ex/" + c[0], c[2])));
            }
        }
    }

    @Test
    void serverAdvertisesTheNewCapabilities() throws Exception {
        org.eclipse.lsp4j.ServerCapabilities caps = new HadraLspServer("test")
                .initialize(new org.eclipse.lsp4j.InitializeParams()).get().getCapabilities();
        assertTrue(caps.getWorkspaceSymbolProvider().getLeft());
        assertTrue(caps.getDocumentHighlightProvider().getLeft());
        assertEquals(List.of("(", ","), caps.getSignatureHelpProvider().getTriggerCharacters());
        assertTrue(caps.getCodeActionProvider().getRight().getCodeActionKinds().contains("source.organizeImports"));
    }
}
