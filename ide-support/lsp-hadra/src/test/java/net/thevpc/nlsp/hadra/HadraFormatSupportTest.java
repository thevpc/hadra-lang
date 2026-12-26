package net.thevpc.nlsp.hadra;

import net.thevpc.nlsp.api.CompletionItem;
import net.thevpc.nlsp.api.Diagnostic;
import net.thevpc.nlsp.api.DiagnosticSeverity;
import net.thevpc.nlsp.api.DocumentSymbol;
import net.thevpc.nlsp.api.Hover;
import net.thevpc.nlsp.api.SemanticToken;
import net.thevpc.nlsp.api.Location;
import net.thevpc.nlsp.api.Position;
import net.thevpc.nlsp.api.Range;
import net.thevpc.nlsp.api.SymbolKind;
import net.thevpc.nlsp.api.TextDocument;
import net.thevpc.nlsp.api.TextEdit;
import net.thevpc.nlsp.api.WorkspaceEdit;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HadraFormatSupportTest {

    private static final HadraFormatSupport SUPPORT = new HadraFormatSupport();

    @BeforeAll
    static void initNuts() {
        Nuts.require("--offline", "--skip-welcome", "--!progress", "--color=never", "--yes",
                "--!init-platforms", "--!init-scripts", "--!init-launchers", "--!switch",
                "--desktop-launcher=unsupported", "--menu-launcher=unsupported", "--user-launcher=unsupported");
    }

    private static TextDocument doc(String name, String text) {
        return new TextDocument("file:///tmp/hadra-test/" + name, "hl", 1, text);
    }

    private static Diagnostic diagnosticWithCode(List<Diagnostic> diagnostics, String code) {
        for (Diagnostic d : diagnostics) {
            if (code.equals(d.code())) {
                return d;
            }
        }
        throw new AssertionError("no diagnostic with code [" + code + "] in " + diagnostics);
    }

    @Test
    void validProgramHasNoDiagnostics() {
        String text = """
                fun int add(int a, int b) -> a + b;
                int x = add(1, 2);
                println(x);
                """;
        List<Diagnostic> diagnostics = SUPPORT.diagnose(doc("valid.hl", text));
        assertTrue(diagnostics.isEmpty(), "diagnostics: " + diagnostics);
    }

    @Test
    void parserAndSemanticErrorsHaveRanges() {
        List<Diagnostic> parse = SUPPORT.diagnose(doc("parse.hl", "int x = ;\n"));
        Diagnostic parseDiag = parse.get(0);
        assertEquals(DiagnosticSeverity.ERROR, parseDiag.severity());
        assertEquals("nlsp-hadra", parseDiag.source());
        assertEquals(Range.of(0, 8, 0, 9), parseDiag.range());

        List<Diagnostic> semantic = SUPPORT.diagnose(doc("semantic.hl",
                "fun int add(int a, int b) -> a + b;\nint y = missing + 1;\n"));
        Diagnostic missing = diagnosticWithCode(semantic, "S044");
        assertTrue(missing.message().contains("missing"), missing.message());
        assertEquals(Range.of(1, 8, 1, 15), missing.range());
    }

    @Test
    void documentSymbolsHaveHierarchyAndRanges() {
        String text = """
                interface Named {
                  String name();
                }
                class Box {
                  int value;
                  fun int getValue() -> value;
                }
                fun int add(int a, int b) -> a + b;
                int top = 1;
                """;
        TextDocument document = doc("symbols.hl", text);
        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(document);
        assertEquals("Named", symbols.get(0).name());
        assertEquals(SymbolKind.INTERFACE, symbols.get(0).kind());
        assertEquals(1, symbols.get(0).children().size());
        assertEquals("name", symbols.get(0).children().get(0).name());

        assertEquals("Box", symbols.get(1).name());
        assertEquals(SymbolKind.CLASS, symbols.get(1).kind());
        assertEquals(2, symbols.get(1).children().size());
        DocumentSymbol field = symbols.get(1).children().stream()
                .filter(s -> s.name().equals("value")).findFirst().orElseThrow();
        DocumentSymbol method = symbols.get(1).children().stream()
                .filter(s -> s.name().equals("getValue")).findFirst().orElseThrow();
        assertEquals(SymbolKind.FIELD, field.kind());
        assertEquals(SymbolKind.METHOD, method.kind());
        assertEquals(Range.of(5, 10, 5, 18), method.selectionRange());

        DocumentSymbol add = symbols.stream().filter(s -> s.name().equals("add")).findFirst().orElseThrow();
        assertEquals(SymbolKind.METHOD, add.kind());
        DocumentSymbol top = symbols.stream().filter(s -> s.name().equals("top")).findFirst().orElseThrow();
        assertEquals(SymbolKind.VARIABLE, top.kind());
    }

    @Test
    void definitionReferencesAndRenameWork() {
        String text = """
                fun int add(int a, int b) -> a + b;
                int x = add(1, 2);
                class Box {
                  fun int get() -> x;
                }
                Box b = Box();
                int y = b.get();
                """;
        TextDocument document = doc("resolve.hl", text);

        List<Location> addDef = SUPPORT.definition(document, Position.of(1, 10));
        assertEquals(1, addDef.size());
        assertEquals(Range.of(0, 8, 0, 11), addDef.get(0).range());
        assertEquals(document.uri(), addDef.get(0).uri());

        List<Location> getDef = SUPPORT.definition(document, Position.of(6, 12));
        assertEquals(Range.of(3, 10, 3, 13), getDef.get(0).range());

        List<Location> boxDef = SUPPORT.definition(document, Position.of(5, 0));
        assertEquals(Range.of(2, 6, 2, 9), boxDef.get(0).range());

        List<Location> addRefs = SUPPORT.references(document, Position.of(0, 8), true);
        assertEquals(2, addRefs.size(), "refs: " + addRefs);
        List<Location> addRefsNoDecl = SUPPORT.references(document, Position.of(0, 8), false);
        assertEquals(1, addRefsNoDecl.size(), "refs: " + addRefsNoDecl);
        assertEquals(Range.of(1, 8, 1, 11), addRefsNoDecl.get(0).range());

        WorkspaceEdit rename = SUPPORT.rename(document, Position.of(1, 8), "sum");
        assertNotNull(rename);
        Map<String, List<TextEdit>> changes = rename.changes();
        assertEquals(1, changes.size());
        List<TextEdit> edits = changes.get(document.uri());
        assertEquals(2, edits.size());
        assertTrue(edits.stream().anyMatch(e -> e.range().equals(Range.of(0, 8, 0, 11))
                && "sum".equals(e.newText())));
        assertTrue(edits.stream().anyMatch(e -> e.range().equals(Range.of(1, 8, 1, 11))
                && "sum".equals(e.newText())));

        assertNull(SUPPORT.rename(document, Position.of(1, 8), "1bad"));
        assertNull(SUPPORT.rename(document, Position.of(1, 8), "class"));
    }

    @Test
    void completionIncludesKeywordsLocalsMembersAndProjectTypes() throws Exception {
        TextDocument document = doc("complete.hl",
                "class Box { int value; fun int getValue() -> value; }\nBox b = Box();\nb.");
        List<CompletionItem> member = SUPPORT.complete(document, Position.of(2, 2));
        assertTrue(member.stream().anyMatch(i -> i.label().equals("value")), "member: " + member);
        assertTrue(member.stream().anyMatch(i -> i.label().equals("getValue")), "member: " + member);

        TextDocument local = doc("local.hl", "fun int f() { int local = 1; lo }");
        List<CompletionItem> localItems = SUPPORT.complete(local, Position.of(0, 29));
        assertTrue(localItems.stream().anyMatch(i -> i.label().equals("local")), "local: " + localItems);

        TextDocument keyword = doc("keyword.hl", "fu");
        List<CompletionItem> keywordItems = SUPPORT.complete(keyword, Position.of(0, 2));
        assertTrue(keywordItems.stream().anyMatch(i -> i.label().equals("fun")), "keywords: " + keywordItems);

        Path dir = Files.createTempDirectory("hadra-complete-project");
        try {
            Files.writeString(dir.resolve("Lib.hl"), "class Helper { }\n");
            Path main = dir.resolve("Main.hl");
            Files.writeString(main, "Hel");
            TextDocument mainDoc = new TextDocument(main.toUri().toString(), "hl", 1, "Hel");
            List<CompletionItem> items = SUPPORT.complete(mainDoc, Position.of(0, 3));
            assertTrue(items.stream().anyMatch(i -> i.label().equals("Helper")), "project: " + items);
        } finally {
            Files.deleteIfExists(dir.resolve("Lib.hl"));
            Files.deleteIfExists(dir.resolve("Main.hl"));
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void overridableConstructsAreDiagnosedAndResolved() {
        String text = """
                @construct fun void retry(int times, Runnable body, Runnable else_){ for(int k=0;k<times;k++){ body.run(); } else_.run(); }
                fun void main(){
                  retry 3 { println("work"); } else { println("give up"); }
                }
                """;
        TextDocument document = doc("construct.hl", text);
        List<Diagnostic> diagnostics = SUPPORT.diagnose(document);
        assertTrue(diagnostics.isEmpty(), "diagnostics: " + diagnostics);

        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(document);
        assertTrue(symbols.stream().anyMatch(s -> s.name().equals("retry") && s.kind() == SymbolKind.METHOD),
                "symbols: " + symbols);

        List<Location> def = SUPPORT.definition(document, Position.of(2, 3));
        assertEquals(1, def.size());
        assertEquals(Range.of(0, 20, 0, 25), def.get(0).range());

        List<Location> refs = SUPPORT.references(document, Position.of(2, 3), true);
        assertEquals(2, refs.size(), "refs: " + refs);
        assertTrue(refs.stream().anyMatch(l -> l.range().equals(Range.of(0, 20, 0, 25))));
        assertTrue(refs.stream().anyMatch(l -> l.range().equals(Range.of(2, 2, 2, 7))));

        WorkspaceEdit rename = SUPPORT.rename(document, Position.of(2, 3), "withRetry");
        assertNotNull(rename);
        assertEquals(2, rename.changes().get(document.uri()).size());

        List<CompletionItem> completion = SUPPORT.complete(document, Position.of(1, 15));
        assertTrue(completion.stream().anyMatch(i -> i.label().equals("retry")), "completion: " + completion);
        assertTrue(completion.stream().anyMatch(i -> i.label().equals("if")), "completion: " + completion);
    }

    @Test
    void hoverAndSemanticTokensComeFromCompilerModel() {
        String text = """
                fun int add(int a, int b) -> a + b;
                int x = add(1, 2);
                """;
        TextDocument document = doc("hover-tokens.hl", text);

        Hover hover = SUPPORT.hover(document, Position.of(1, 10));
        assertNotNull(hover);
        assertTrue(hover.contents().contains("function add(int a, int b)"), hover.contents());
        assertEquals(Range.of(1, 8, 1, 11), hover.range());

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("keyword")
                && t.range().equals(Range.of(0, 0, 0, 3))), "keyword: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("function")
                && t.range().equals(Range.of(0, 8, 0, 11))
                && t.modifiers().contains("declaration")), "declaration: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("variable")
                && t.range().equals(Range.of(1, 4, 1, 5))), "variable: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("number")
                && t.range().equals(Range.of(1, 12, 1, 13))), "number: " + tokens);
    }

    @Test
    void crossFileProjectDiagnosticsDefinitionReferencesAndRename(@TempDir Path dir) throws Exception {
        Path lib = dir.resolve("Lib.hl");
        Path main = dir.resolve("Main.hl");
        String libText = "class Helper { }\nclass Lib {\n  fun int twice(int v) -> v * 2;\n}\n";
        String mainText = "Lib l = Lib();\nint r = l.twice(3);\n";
        Files.writeString(lib, libText);
        Files.writeString(main, mainText);
        TextDocument mainDoc = new TextDocument(main.toUri().toString(), "hl", 1, mainText);
        List<Diagnostic> diagnostics = SUPPORT.diagnose(mainDoc);
        assertTrue(diagnostics.isEmpty(), "cross-file diagnostics: " + diagnostics);

        List<Location> definition = SUPPORT.definition(mainDoc, Position.of(1, 12));
        assertEquals(1, definition.size());
        assertEquals(lib.toUri().toString(), definition.get(0).uri());
        assertEquals(Range.of(2, 10, 2, 15), definition.get(0).range());

        List<Location> references = SUPPORT.references(mainDoc, Position.of(1, 12), true);
        assertEquals(2, references.size(), "cross-file references: " + references);
        assertTrue(references.stream().anyMatch(l -> l.uri().equals(lib.toUri().toString())));
        assertTrue(references.stream().anyMatch(l -> l.uri().equals(mainDoc.uri())));

        WorkspaceEdit rename = SUPPORT.rename(mainDoc, Position.of(1, 12), "doubleIt");
        assertNotNull(rename);
        assertEquals(2, rename.changes().size(), "changes: " + rename.changes());
        assertEquals(1, rename.changes().get(lib.toUri().toString()).size());
        assertEquals(1, rename.changes().get(mainDoc.uri()).size());
    }
}
