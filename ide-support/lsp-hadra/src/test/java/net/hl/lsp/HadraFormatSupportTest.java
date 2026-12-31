package net.hl.lsp;

import net.hl.lsp.api.CompletionItem;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.DiagnosticSeverity;
import net.hl.lsp.api.DocumentSymbol;
import net.hl.lsp.api.FormattingOptions;
import net.hl.lsp.api.Hover;
import net.hl.lsp.api.SemanticToken;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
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

    private static void assertRefused(String code, org.junit.jupiter.api.function.Executable call) {
        net.hl.lsp.api.RenameException e = org.junit.jupiter.api.Assertions.assertThrows(
                net.hl.lsp.api.RenameException.class, call);
        assertEquals(code, e.code());
    }

    private static Position positionOf(String text, String needle) {
        int offset = text.indexOf(needle);
        if (offset < 0) {
            throw new IllegalArgumentException("not found: " + needle);
        }
        int line = 0;
        int column = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                column = 0;
            } else {
                column++;
            }
        }
        return Position.of(line, column);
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
        assertEquals("hadra-lang", parseDiag.source());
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

        assertRefused("HL-E-RENAME-INVALID-NAME", () -> SUPPORT.rename(document, Position.of(1, 8), "1bad"));
        assertRefused("HL-E-RENAME-INVALID-NAME", () -> SUPPORT.rename(document, Position.of(1, 8), "class"));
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
    void dialectV1IsRewrittenByCompilerFrontEndAndMappedBack() {
        String text = """
                @dialect prelude;
                type Box(Int value) {
                  fun Bool positive() -> value > 0;
                  fun Int twice(Int v) -> v * 2;
                }
                Box b = Box(5);
                Bool ok = b.positive();
                Int r = b.twice(3);
                """;
        TextDocument document = doc("v1.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(document);
        DocumentSymbol box = symbols.stream().filter(s -> s.name().equals("Box")).findFirst().orElseThrow();
        assertEquals(SymbolKind.CLASS, box.kind());
        assertEquals(Range.of(1, 5, 1, 8), box.selectionRange());
        DocumentSymbol positive = box.children().stream()
                .filter(s -> s.name().equals("positive")).findFirst().orElseThrow();
        assertEquals(Range.of(2, 11, 2, 19), positive.selectionRange());
        DocumentSymbol twice = box.children().stream()
                .filter(s -> s.name().equals("twice")).findFirst().orElseThrow();
        assertEquals(Range.of(3, 10, 3, 15), twice.selectionRange());

        List<Location> positiveDef = SUPPORT.definition(document, Position.of(6, 12));
        assertEquals(1, positiveDef.size());
        assertEquals(Range.of(2, 11, 2, 19), positiveDef.get(0).range());
        List<Location> twiceDef = SUPPORT.definition(document, Position.of(7, 10));
        assertEquals(1, twiceDef.size());
        assertEquals(Range.of(3, 10, 3, 15), twiceDef.get(0).range());

        List<Location> positiveRefs = SUPPORT.references(document, Position.of(2, 11), true);
        assertEquals(2, positiveRefs.size(), "refs: " + positiveRefs);

        List<CompletionItem> member = SUPPORT.complete(document, Position.of(6, 10));
        assertTrue(member.stream().anyMatch(i -> i.label().equals("positive")), "member: " + member);
        assertTrue(member.stream().anyMatch(i -> i.label().equals("twice")), "member: " + member);

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("type")
                && t.range().equals(Range.of(2, 6, 2, 10))), "Bool type token: " + tokens);
        Hover boolHover = SUPPORT.hover(document, Position.of(2, 7));
        assertNotNull(boolHover);
        assertTrue(boolHover.contents().contains("type boolean"), boolHover.contents());

        List<Diagnostic> bad = SUPPORT.diagnose(doc("v1-error.hl",
                "@dialect prelude;\ntype Box(Int value) { }\nBox b = Box(5);\nInt z = b.missing();\n"));
        Diagnostic diag = diagnosticWithCode(bad, "S044");
        assertEquals(Range.of(3, 10, 3, 17), diag.range());
    }

    @Test
    void parserKeywordsMissingFromLexerAreHighlighted() {
        String text = "fun void main() { throw RuntimeException(\"x\"); }";
        TextDocument document = doc("throw.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty(), "diagnostics: " + SUPPORT.diagnose(document));
        Hover hover = SUPPORT.hover(document, Position.of(0, 20));
        assertNotNull(hover);
        assertTrue(hover.contents().contains("keyword throw"), hover.contents());
        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("keyword")
                && t.range().equals(Range.of(0, 18, 0, 23))), "throw token: " + tokens);
    }

    @Test
    void annotationNamesAreHighlightedAsDecorators() {
        String text = """
                @construct fun void retry(int times, Runnable body, Runnable else_) {
                    body.run();
                    else_.run();
                }
                """;
        TextDocument document = doc("annotation.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty(), "diagnostics: " + SUPPORT.diagnose(document));

        Hover hover = SUPPORT.hover(document, Position.of(0, 3));
        assertNotNull(hover);
        assertTrue(hover.contents().contains("annotation @construct"), hover.contents());

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("decorator")
                && t.range().equals(Range.of(0, 1, 0, 10))), "decorator token: " + tokens);
    }

    @Test
    void typeParametersResolveAsLocalSymbols() {
        String text = """
                class Box<T> {
                  T value;
                  fun <U> U id(U v) -> v;
                }
                """;
        TextDocument document = doc("typeparams.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        List<Location> classT = SUPPORT.definition(document, Position.of(1, 3));
        assertEquals(1, classT.size());
        assertEquals(Range.of(0, 10, 0, 11), classT.get(0).range());
        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("typeParameter")
                && t.range().equals(Range.of(1, 2, 1, 3))), "field type T: " + tokens);

        WorkspaceEdit renameT = SUPPORT.rename(document, Position.of(1, 3), "E");
        assertNotNull(renameT);
        assertEquals(2, renameT.changes().get(document.uri()).size());

        List<Location> methodU = SUPPORT.definition(document, Position.of(2, 11));
        assertEquals(1, methodU.size());
        assertEquals(Range.of(2, 7, 2, 8), methodU.get(0).range());
        WorkspaceEdit renameU = SUPPORT.rename(document, Position.of(2, 11), "V");
        assertNotNull(renameU);
        assertEquals(3, renameU.changes().get(document.uri()).size());

        TextDocument completing = doc("typeparams-complete.hl", "class Box<T> { T value; T }");
        List<CompletionItem> items = SUPPORT.complete(completing, Position.of(0, 27));
        assertTrue(items.stream().anyMatch(i -> i.label().equals("T")),
                "type parameter completion: " + items);
    }

    @Test
    void extendsClauseTypesResolveAndRename() {
        String text = """
                class Base { }
                class Sub : Base { }
                """;
        TextDocument document = doc("extends.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        List<Location> declDef = SUPPORT.definition(document, Position.of(0, 7));
        assertEquals(1, declDef.size());
        assertEquals(Range.of(0, 6, 0, 10), declDef.get(0).range());

        Position baseUse = Position.of(1, 13);
        List<Location> def = SUPPORT.definition(document, baseUse);
        assertEquals(1, def.size());
        assertEquals(Range.of(0, 6, 0, 10), def.get(0).range());

        List<Location> refs = SUPPORT.references(document, Position.of(0, 6), true);
        assertEquals(2, refs.size(), "refs: " + refs);

        WorkspaceEdit rename = SUPPORT.rename(document, baseUse, "Parent");
        assertNotNull(rename);
        assertEquals(2, rename.changes().get(document.uri()).size());
    }

    @Test
    void enumDeclarationAndConstantsResolveWithoutSyntheticHelpers() {
        String text = """
                @dialect prelude;
                @enum type Kind { INCOME, EXPENSE, TRANSFER }
                Kind k = Kind.INCOME;
                """;
        TextDocument document = doc("enum.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(document);
        DocumentSymbol kind = symbols.stream().filter(s -> s.name().equals("Kind")).findFirst().orElseThrow();
        assertEquals(SymbolKind.ENUM, kind.kind());
        assertEquals(Range.of(1, 11, 1, 15), kind.selectionRange());
        assertEquals(List.of("INCOME", "EXPENSE", "TRANSFER"),
                kind.children().stream().map(DocumentSymbol::name).toList());
        assertEquals(List.of(SymbolKind.ENUM_MEMBER, SymbolKind.ENUM_MEMBER, SymbolKind.ENUM_MEMBER),
                kind.children().stream().map(DocumentSymbol::kind).toList());
        List<SemanticToken> constants = SUPPORT.semanticTokens(document);
        assertTrue(constants.stream().anyMatch(t -> t.type().equals("enumMember")
                && t.range().equals(Range.of(1, 18, 1, 24))), "enum constant token: " + constants);
        assertFalse(symbols.stream().anyMatch(s -> s.name().equals("valueOf") || s.name().equals("values")),
                "synthetic enum helpers: " + symbols);

        List<Location> declDef = SUPPORT.definition(document, Position.of(1, 11));
        assertEquals(1, declDef.size());
        assertEquals(Range.of(1, 11, 1, 15), declDef.get(0).range());
        WorkspaceEdit declRename = SUPPORT.rename(document, Position.of(1, 11), "Type");
        assertNotNull(declRename);
        assertEquals(3, declRename.changes().get(document.uri()).size());

        List<Location> def = SUPPORT.definition(document, Position.of(2, 10));
        assertEquals(1, def.size());
        assertEquals(Range.of(1, 11, 1, 15), def.get(0).range());

        WorkspaceEdit rename = SUPPORT.rename(document, Position.of(2, 10), "Type");
        assertNotNull(rename);
        assertEquals(3, rename.changes().get(document.uri()).size());

        List<Location> constantDef = SUPPORT.definition(document, Position.of(2, 15));
        assertEquals(1, constantDef.size());
        assertEquals(Range.of(1, 18, 1, 24), constantDef.get(0).range());
    }

    @Test
    void generatedV1ProjectTemplatesHaveNoDiagnostics(@TempDir Path dir) throws Exception {
        Path module = dir.resolve("module.hl");
        Path main = dir.resolve("src/main/hl/com/example/demo/Main.hl");
        Path demo = main.getParent().resolve("Demo.hl");
        Files.createDirectories(main.getParent());
        String moduleText = """
                def module "com.example:demo#1.0" {
                }
                """;
        String mainText = """
                def package com.example.demo;

                fun Void main(String[] args) {
                    println("Hello from HadraLang!");
                }
                """;
        String demoText = """
                def package com.example.demo;

                type Demo() {

                }
                """;
        Files.writeString(module, moduleText);
        Files.writeString(main, mainText);
        Files.writeString(demo, demoText);

        TextDocument mainDoc = new TextDocument(main.toUri().toString(), "hl", 1, mainText);
        TextDocument demoDoc = new TextDocument(demo.toUri().toString(), "hl", 1, demoText);
        assertTrue(SUPPORT.diagnose(mainDoc).isEmpty(), "Main.hl diagnostics: " + SUPPORT.diagnose(mainDoc));
        assertTrue(SUPPORT.diagnose(demoDoc).isEmpty(), "Demo.hl diagnostics: " + SUPPORT.diagnose(demoDoc));
        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(demoDoc);
        DocumentSymbol demoSymbol = symbols.stream()
                .filter(s -> s.name().equals("Demo")).findFirst()
                .orElseThrow(() -> new AssertionError("Demo symbol missing: " + symbols));
        assertEquals(SymbolKind.CLASS, demoSymbol.kind());
    }

    @Test
    void workspaceModuleCodeInheritsV1DialectFromModuleDescriptor(@TempDir Path dir) throws Exception {
        Path module = dir.resolve("module.hl");
        Path money = dir.resolve("src/main/hl/com/example/core/Money.hl");
        Files.createDirectories(money.getParent());
        Files.writeString(module, """
                def module "com.example:core#1.0" {
                }
                """);
        String moneyText = """
                def package com.example.core;

                type Money(Int cents, String currency) {
                    fun Int amount() -> cents;
                }
                *******************************************************************************
                """.replace("*******************************************************************************", "");
        Files.writeString(money, moneyText);

        TextDocument moneyDoc = new TextDocument(money.toUri().toString(), "hl", 1, moneyText);
        List<Diagnostic> diagnostics = SUPPORT.diagnose(moneyDoc);
        assertTrue(diagnostics.isEmpty(), "v1 module diagnostics: " + diagnostics);
        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(moneyDoc);
        DocumentSymbol moneySymbol = symbols.stream()
                .filter(s -> s.name().equals("Money")).findFirst().orElseThrow();
        assertEquals(SymbolKind.CLASS, moneySymbol.kind());
        assertTrue(moneySymbol.children().stream().anyMatch(s -> s.name().equals("amount")),
                "methods: " + moneySymbol.children());
        List<Location> def = SUPPORT.definition(moneyDoc, Position.of(3, 25));
        assertEquals(1, def.size());
        assertEquals(Range.of(2, 15, 2, 20), def.get(0).range());
    }

    @Test
    void moduleDependencyAndModuleReferenceDefinitionsResolveInWorkspace(@TempDir Path dir) throws Exception {
        Path appDir = dir.resolve("app");
        Path coreDir = dir.resolve("core");
        Files.createDirectories(appDir);
        Files.createDirectories(coreDir);
        Path rootModule = dir.resolve("module.hl");
        Path coreModule = coreDir.resolve("module.hl");
        Path appModule = appDir.resolve("module.hl");
        String rootText = """
                def module "com.example:shop#1.0" {
                    modules { "app"  "core"  "web" }
                }
                """;
        String appText = """
                def module "com.example:app#1.0" {
                    deps {
                        "com.example:core#1.0"
                    }
                }
                """;
        String coreText = """
                def module "com.example:core#1.0" {
                }
                """;
        Path webDir = dir.resolve("web");
        Files.createDirectories(webDir);
        Path webModule = webDir.resolve("module.hl");
        String webText = """
                def module "com.example:web#1.0" {
                    deps {
                        "com.example:core#1.0"
                    }
                }
                """;
        Files.writeString(rootModule, rootText);
        Files.writeString(appModule, appText);
        Files.writeString(coreModule, coreText);
        Files.writeString(webModule, webText);

        TextDocument appDoc = new TextDocument(appModule.toUri().toString(), "hl", 1, appText);
        List<Location> depDef = SUPPORT.definition(appDoc, Position.of(2, 12));
        assertEquals(1, depDef.size(), "dependency definition: " + depDef);
        assertEquals(coreModule.toUri().toString(), depDef.get(0).uri());
        assertEquals(Range.of(0, 11, 0, 33), depDef.get(0).range());

        TextDocument rootDoc = new TextDocument(rootModule.toUri().toString(), "hl", 1, rootText);
        List<Location> moduleRefDef = SUPPORT.definition(rootDoc, Position.of(1, 23));
        assertEquals(1, moduleRefDef.size(), "module reference definition: " + moduleRefDef);
        assertEquals(coreModule.toUri().toString(), moduleRefDef.get(0).uri());

        TextDocument coreDoc = new TextDocument(coreModule.toUri().toString(), "hl", 1, coreText);
        List<Location> refs = SUPPORT.references(coreDoc, Position.of(0, 15), true);
        assertTrue(refs.stream().anyMatch(l -> l.uri().equals(coreModule.toUri().toString())),
                "core declaration: " + refs);
        assertTrue(refs.stream().anyMatch(l -> l.uri().equals(appModule.toUri().toString())),
                "app dependency: " + refs);
        assertTrue(refs.stream().anyMatch(l -> l.uri().equals(webModule.toUri().toString())),
                "web dependency: " + refs);
        assertTrue(refs.stream().anyMatch(l -> l.uri().equals(rootModule.toUri().toString())),
                "root module reference: " + refs);
        List<Location> refsNoDecl = SUPPORT.references(coreDoc, Position.of(0, 15), false);
        assertEquals(refs.size() - 1, refsNoDecl.size(), "without declaration: " + refsNoDecl);
    }

    @Test
    void formattingNormalizesIndentationAndIsIdempotent() {
        String text = """
                class Box {
                int x;
                fun int get() {
                return x;
                }
                }
                """;
        TextDocument document = doc("format.hl", text);
        List<TextEdit> edits = SUPPORT.format(document, new FormattingOptions(2, true));
        assertEquals(1, edits.size());
        String formatted = edits.get(0).newText();
        assertEquals("""
                    class Box {
                      int x;
                      fun int get() {
                        return x;
                      }
                    }
                    """, formatted);
        TextDocument formattedDoc = doc("format.hl", formatted);
        assertTrue(SUPPORT.format(formattedDoc, new FormattingOptions(2, true)).isEmpty());

        String moduleText = """
                def module "x:y#1.0" {
                deps {
                "a:b#1.0"
                }
                }
                """;
        TextDocument moduleDoc = doc("module.hl", moduleText);
        List<TextEdit> moduleEdits = SUPPORT.format(moduleDoc, new FormattingOptions(4, true));
        assertEquals(1, moduleEdits.size());
        assertEquals("""
                    def module "x:y#1.0" {
                        deps {
                            "a:b#1.0"
                        }
                    }
                    """, moduleEdits.get(0).newText());
    }

    @Test
    void snapshotCacheInvalidatesWhenDocumentTextChanges() {
        TextDocument valid = doc("cache.hl", "fun int f() -> 1;\nint x = f();\n");
        assertTrue(SUPPORT.diagnose(valid).isEmpty());
        assertTrue(SUPPORT.documentSymbols(valid).stream().anyMatch(s -> s.name().equals("f")));

        TextDocument broken = doc("cache.hl", "fun int f() -> ;\n");
        assertFalse(SUPPORT.diagnose(broken).isEmpty(), "changed text must not reuse cached diagnostics");

        TextDocument semantic = doc("cache.hl", "fun int f() -> 1;\nint x = missing;\n");
        assertFalse(SUPPORT.diagnose(semantic).isEmpty(), "semantic error after edit must be reported");
        assertTrue(SUPPORT.documentSymbols(semantic).stream().anyMatch(s -> s.name().equals("x")));
    }

    @Test
    void importTypesResolveToExternalSymbols() {
        String text = """
                import java.util.List;
                import java.util.ArrayList;
                fun void main() {
                  List<String> l = ArrayList();
                }
                """;
        TextDocument document = doc("imports.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty(), "diagnostics: " + SUPPORT.diagnose(document));

        Position importList = Position.of(0, 18);
        Hover hover = SUPPORT.hover(document, importList);
        assertNotNull(hover);
        assertTrue(hover.contents().contains("java.util.List"), hover.contents());
        assertTrue(SUPPORT.definition(document, importList).isEmpty());
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.rename(document, importList, "ArrayList"));
        List<Location> refs = SUPPORT.references(document, importList, true);
        assertEquals(2, refs.size(), "import + type usage: " + refs);

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("interface")
                && t.range().equals(Range.of(0, 17, 0, 21))), "import token: " + tokens);
    }

    @Test
    void packageDeclarationsAndWildcardImportsResolveAsNamespaces() {
        String text = """
                def package foo.bar;
                import java.util.*;
                fun void main() { }
                """;
        TextDocument document = doc("packages.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty(), "diagnostics: " + SUPPORT.diagnose(document));

        Hover packageHover = SUPPORT.hover(document, Position.of(0, 14));
        assertNotNull(packageHover);
        assertTrue(packageHover.contents().contains("package foo.bar"), packageHover.contents());
        Hover importHover = SUPPORT.hover(document, Position.of(1, 9));
        assertNotNull(importHover);
        assertTrue(importHover.contents().contains("import package java.util.*"), importHover.contents());

        List<Location> refs = SUPPORT.references(document, Position.of(0, 14), true);
        assertEquals(1, refs.size(), "package declaration: " + refs);

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("namespace")
                && t.range().equals(Range.of(0, 12, 0, 15))), "package token: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("namespace")
                && t.range().equals(Range.of(0, 16, 0, 19))), "package segment token: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("namespace")
                && t.range().equals(Range.of(1, 7, 1, 11))), "wildcard package token: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("namespace")
                && t.range().equals(Range.of(1, 12, 1, 16))), "wildcard package segment token: " + tokens);
    }

    @Test
    void externalLibrarySymbolsDriveHoverReferencesAndSemanticTokens() {
        String text = """
                import java.util.*;
                fun void main() {
                  int x = Integer.parseInt("42");
                  println(x);
                  List<String> l = ArrayList();
                  l.add("a");
                  String s = "hi";
                  s.length();
                  Math.max(1, 2);
                }
                """;
        TextDocument document = doc("external.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        Position parsePos = positionOf(text, "parseInt");
        Hover parseHover = SUPPORT.hover(document, parsePos);
        assertNotNull(parseHover);
        assertTrue(parseHover.contents().contains("parseInt(java.lang.String)"), parseHover.contents());
        assertTrue(parseHover.contents().contains("Type: `int`"), parseHover.contents());
        assertTrue(SUPPORT.definition(document, parsePos).isEmpty(), "library method has no workspace declaration");
        assertEquals(1, SUPPORT.references(document, parsePos, true).size());
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.rename(document, parsePos, "parse"));

        Position integerPos = positionOf(text, "Integer");
        Hover typeHover = SUPPORT.hover(document, integerPos);
        assertNotNull(typeHover);
        assertTrue(typeHover.contents().contains("java.lang.Integer"), typeHover.contents());

        Position listPos = positionOf(text, "List<String>");
        Hover listHover = SUPPORT.hover(document, listPos);
        assertNotNull(listHover);
        assertTrue(listHover.contents().contains("type interface java.util.List"), listHover.contents());
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.rename(document, listPos, "ArrayList"));

        Position addPos = positionOf(text, "add");
        Hover addHover = SUPPORT.hover(document, addPos);
        assertNotNull(addHover);
        assertTrue(addHover.contents().contains("add(java.util.List<java.lang.String>"), addHover.contents());

        List<SemanticToken> tokens = SUPPORT.semanticTokens(document);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("class")
                && t.range().start().equals(integerPos)), "Integer token: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("function")
                && t.range().start().equals(parsePos)), "parseInt token: " + tokens);
        assertTrue(tokens.stream().anyMatch(t -> t.type().equals("interface")
                && t.range().start().equals(listPos)), "List token: " + tokens);
    }

    @Test
    void genericLocalTypesResolveAndRenameAsLocalSymbols() {
        String text = """
                import java.util.*;
                class Box<T> { T x; }
                fun void main() {
                  Box<String> b = Box();
                  List<String> l = ArrayList();
                }
                """;
        TextDocument document = doc("generic-local.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty());

        Position typeUse = positionOf(text, "Box<String>");
        List<Location> def = SUPPORT.definition(document, typeUse);
        assertEquals(1, def.size());
        assertEquals(Range.of(1, 6, 1, 9), def.get(0).range());

        List<Location> refs = SUPPORT.references(document, Position.of(1, 6), true);
        assertEquals(3, refs.size(), "declaration + parameterized type + constructor: " + refs);

        WorkspaceEdit rename = SUPPORT.rename(document, typeUse, "Crate");
        assertNotNull(rename);
        assertEquals(3, rename.changes().get(document.uri()).size());

        Position listPos = positionOf(text, "List<String>");
        assertTrue(SUPPORT.hover(document, listPos).contents().contains("java.util.List"));
        assertTrue(SUPPORT.definition(document, listPos).isEmpty());
        assertRefused("HL-E-RENAME-LIBRARY", () -> SUPPORT.rename(document, listPos, "ArrayList"));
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
    void workspaceModuleDescriptorIsNotMixedWithSiblingCodeSources(@TempDir Path dir) throws Exception {
        Path module = dir.resolve("module.hl");
        Path main = dir.resolve("src/main/hl/com/example/app/Main.hl");
        Files.createDirectories(main.getParent());
        String moduleText = """
                def module "com.example:app#1.0" {
                    deps {
                        "com.example:core#1.0"
                        "org.slf4j:slf4j-api" for runtime
                    }
                    props {
                        app.version ?= "1.0"
                    }
                }
                """;
        String mainText = """
                def package com.example.app;
                fun Void main(String[] args) { println("ok"); }
                """;
        Files.writeString(module, moduleText);
        Files.writeString(main, mainText);

        TextDocument moduleDoc = new TextDocument(module.toUri().toString(), "hl", 1, moduleText);
        assertTrue(SUPPORT.diagnose(moduleDoc).isEmpty(),
                "module diagnostics: " + SUPPORT.diagnose(moduleDoc));
        List<DocumentSymbol> moduleSymbols = SUPPORT.documentSymbols(moduleDoc);
        assertEquals(1, moduleSymbols.size(), "module symbols: " + moduleSymbols);
        assertEquals("app", moduleSymbols.get(0).name());
        assertEquals(SymbolKind.MODULE, moduleSymbols.get(0).kind());
        assertTrue(moduleSymbols.get(0).detail().contains("com.example:app#1.0"),
                moduleSymbols.get(0).detail());
        DocumentSymbol depsSection = moduleSymbols.get(0).children().stream()
                .filter(s -> s.name().equals("deps")).findFirst().orElseThrow();
        assertEquals(2, depsSection.children().size(), "deps: " + depsSection.children());
        assertTrue(depsSection.children().stream()
                .anyMatch(s -> s.name().equals("com.example:core")), "deps: " + depsSection.children());
        assertTrue(depsSection.children().stream()
                .anyMatch(s -> s.detail().contains("for runtime")), "deps: " + depsSection.children());
        DocumentSymbol propsSection = moduleSymbols.get(0).children().stream()
                .filter(s -> s.name().equals("props")).findFirst().orElseThrow();
        assertEquals(1, propsSection.children().size(), "props: " + propsSection.children());
        assertEquals("app.version", propsSection.children().get(0).name());
        assertEquals(SymbolKind.PROPERTY, propsSection.children().get(0).kind());

        Hover moduleHover = SUPPORT.hover(moduleDoc, Position.of(0, 15));
        assertNotNull(moduleHover);
        assertTrue(moduleHover.contents().contains("module com.example:app#1.0"),
                moduleHover.contents());
        Hover depHover = SUPPORT.hover(moduleDoc, Position.of(2, 12));
        assertNotNull(depHover);
        assertTrue(depHover.contents().contains("dependency com.example:core#1.0"),
                depHover.contents());
        Hover propHover = SUPPORT.hover(moduleDoc, Position.of(6, 10));
        assertNotNull(propHover);
        assertTrue(propHover.contents().contains("app.version ?= 1.0"), propHover.contents());

        List<SemanticToken> moduleTokens = SUPPORT.semanticTokens(moduleDoc);
        assertTrue(moduleTokens.stream().anyMatch(t -> t.type().equals("keyword")
                && t.range().equals(Range.of(1, 4, 1, 8))), "deps section token: " + moduleTokens);
        assertTrue(moduleTokens.stream().anyMatch(t -> t.type().equals("property")
                && t.range().equals(Range.of(6, 8, 6, 19))), "property token: " + moduleTokens);
        assertTrue(moduleTokens.stream().anyMatch(t -> t.type().equals("namespace")
                && t.range().start().line() == 2), "dependency token: " + moduleTokens);

        String completingModuleText = """
                def module "com.example:app#1.0" {
                    de
                }
                """;
        TextDocument completingModule = new TextDocument(module.toUri().toString(), "hl", 4,
                completingModuleText);
        List<CompletionItem> sectionItems = SUPPORT.complete(completingModule, Position.of(1, 6));
        assertTrue(sectionItems.stream().anyMatch(i -> i.label().equals("deps")),
                "module sections: " + sectionItems);

        String scopeText = """
                def module "com.example:app#1.0" {
                    deps {
                        "org.example:core#1.0" for ru
                    }
                }
                """;
        TextDocument scopeDoc = new TextDocument(module.toUri().toString(), "hl", 5, scopeText);
        List<CompletionItem> scopeItems = SUPPORT.complete(scopeDoc, Position.of(2, 37));
        assertTrue(scopeItems.stream().anyMatch(i -> i.label().equals("runtime")),
                "dependency scopes: " + scopeItems);

        TextDocument incompleteModule = new TextDocument(module.toUri().toString(), "hl", 3,
                "def module \"com.example:app#1.0\" {\n    deps {\n");
        List<Diagnostic> incompleteErrors = SUPPORT.diagnose(incompleteModule);
        assertEquals(1, incompleteErrors.size(), "incomplete module errors: " + incompleteErrors);
        assertEquals("HL_MODULE", incompleteErrors.get(0).code());
        assertEquals(Range.of(1, 9, 1, 10), incompleteErrors.get(0).range());

        TextDocument brokenModule = new TextDocument(module.toUri().toString(), "hl", 2, """
                def module "com.example:app#1.0" {
                    deps {
                        "not-a-coordinate"
                    }
                }
                """);
        List<Diagnostic> moduleErrors = SUPPORT.diagnose(brokenModule);
        assertEquals(1, moduleErrors.size(), "module errors: " + moduleErrors);
        assertEquals("HL_MODULE", moduleErrors.get(0).code());
        assertEquals(Range.of(2, 8, 2, 26), moduleErrors.get(0).range());
        assertTrue(moduleErrors.get(0).message().contains("invalid coordinate"),
                moduleErrors.get(0).message());

        TextDocument mainDoc = new TextDocument(main.toUri().toString(), "hl", 1, mainText);
        assertTrue(SUPPORT.diagnose(mainDoc).isEmpty(),
                "code diagnostics: " + SUPPORT.diagnose(mainDoc));
        assertTrue(SUPPORT.documentSymbols(mainDoc).stream()
                .anyMatch(s -> s.name().equals("main")), "symbols for sibling code remain available");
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

    @Test
    void typeDeclarationsOfStandardDialectV1AreSymbolsOfTheirKind() {
        String text = """
                def package demo.shapes;
                @interface type Shape { fun Double area(); }
                @enum type Unit { CM, M }
                type Square(Double side) : Shape { fun Double area() -> side * side; }
                type Names = java.util.List<String>;
                """;
        TextDocument document = doc("types.hl", text);
        assertTrue(SUPPORT.diagnose(document).isEmpty(), "diagnostics: " + SUPPORT.diagnose(document));
        List<DocumentSymbol> symbols = SUPPORT.documentSymbols(document);
        assertEquals(SymbolKind.INTERFACE, symbols.stream().filter(s -> s.name().equals("Shape")).findFirst().orElseThrow().kind());
        assertEquals(SymbolKind.ENUM, symbols.stream().filter(s -> s.name().equals("Unit")).findFirst().orElseThrow().kind());
        DocumentSymbol square = symbols.stream().filter(s -> s.name().equals("Square")).findFirst().orElseThrow();
        assertEquals(SymbolKind.CLASS, square.kind());
        assertEquals(Range.of(3, 5, 3, 11), square.selectionRange());
    }
}
