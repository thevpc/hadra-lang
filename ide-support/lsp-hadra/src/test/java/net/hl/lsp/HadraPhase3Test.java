package net.hl.lsp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import net.hl.lsp.api.FormattingOptions;
import net.hl.lsp.api.InlayHintInfo;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.thevpc.nuts.Nuts;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HadraPhase3Test {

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
            write("com/ex/Foo.hl", FOO);
        }

        TextDocument write(String rel, String text) throws Exception {
            Path f = dir.resolve("src/main/hl").resolve(rel);
            Files.createDirectories(f.getParent());
            Files.writeString(f, text);
            return new TextDocument(f.toUri().toString(), "hl", 1, text);
        }
    }

    private static String apply(TextDocument doc, List<TextEdit> edits) {
        List<TextEdit> sorted = new ArrayList<>(edits);
        sorted.sort(Comparator.comparingInt((TextEdit e) -> doc.offsetAt(e.range().start())).reversed());
        StringBuilder sb = new StringBuilder(doc.text());
        for (TextEdit e : sorted) {
            sb.replace(doc.offsetAt(e.range().start()), doc.offsetAt(e.range().end()), e.newText());
        }
        return sb.toString();
    }

    @Test
    void lineDiffFindsMinimalHunks() {
        List<String> a = LineDiff.lines("a\nb\nc\nd\ne\n");
        List<String> b = LineDiff.lines("a\nB\nc\nd\nE\nf\n");
        List<LineDiff.Hunk> hunks = LineDiff.diff(a, b);
        assertEquals(List.of(new LineDiff.Hunk(1, 2, 1, 2), new LineDiff.Hunk(4, 5, 4, 6)), hunks);
        assertTrue(LineDiff.diff(a, a).isEmpty());
        assertEquals("x\ny", String.join("", LineDiff.lines("x\ny")));
    }

    @Test
    void rangeFormattingTouchesOnlyTheRequestedLines() {
        String text = "fun Void a() {\nprintln(1);\n}\nfun Void b() {\nprintln(2);\n}\n";
        TextDocument doc = new TextDocument("file:///tmp/hadra-test/fmt.hl", "hl", 1, text);
        List<TextEdit> whole = SUPPORT.format(doc, FormattingOptions.defaults());
        assertFalse(whole.isEmpty(), "the formatter has something to do here");
        List<TextEdit> ranged = SUPPORT.formatRange(doc, Range.of(0, 0, 2, 1), FormattingOptions.defaults());
        assertFalse(ranged.isEmpty());
        String result = apply(doc, ranged);
        String[] lines = result.split("\n", -1);
        assertEquals("fun Void b() {", lines[lines.length - 4], "second function untouched: " + result);
        assertEquals("println(2);", lines[lines.length - 3], "second function untouched: " + result);
        assertTrue(lines[1].startsWith(" "), "first function body indented: " + result);
        // everything formatted when the range covers the document
        assertEquals(whole.get(0).newText(),
                apply(doc, SUPPORT.formatRange(doc, Range.of(0, 0, 6, 0), FormattingOptions.defaults())));
    }

    @Test
    void inlayHintsNameArgumentsAndShowInferredTypes(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nfun Void m() {\n    Foo f = Foo(1, \"a\");\n    val total = f.get(2);\n"
                + "    Int d = 5;\n    println(f.get(d));\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);
        List<InlayHintInfo> hints = SUPPORT.inlayHints(doc, Range.of(0, 0, 8, 0));
        List<String> labels = hints.stream().map(h -> h.position().line() + ":" + h.label()).toList();
        assertTrue(labels.contains("3:x:") && labels.contains("3:name:"), labels.toString());
        assertTrue(labels.contains("4:d:"), labels.toString());
        assertTrue(labels.contains("4:: Int"), labels.toString());
        assertTrue(labels.stream().noneMatch(l -> l.startsWith("6:")), "argument `d` already is the parameter name: " + labels);
        assertEquals(3, hints.get(0).position().line());
        assertEquals(List.of("x:"), SUPPORT.inlayHints(doc, Range.of(3, 12, 3, 18)).stream().map(InlayHintInfo::label).toList(),
                "only hints inside the requested range");
    }

    private static List<Integer> applyDelta(List<Integer> old, org.eclipse.lsp4j.SemanticTokensDelta delta) {
        List<Integer> out = new ArrayList<>(old);
        List<org.eclipse.lsp4j.SemanticTokensEdit> edits = new ArrayList<>(delta.getEdits());
        edits.sort(Comparator.comparingInt(org.eclipse.lsp4j.SemanticTokensEdit::getStart).reversed());
        for (org.eclipse.lsp4j.SemanticTokensEdit e : edits) {
            for (int i = 0; i < e.getDeleteCount(); i++) {
                out.remove(e.getStart());
            }
            out.addAll(e.getStart(), e.getData());
        }
        return out;
    }

    @Test
    void semanticTokensSupportRangeAndDelta() throws Exception {
        HadraLspServer server = new HadraLspServer("test");
        String text = "fun Int add(Int a, Int b) -> a + b;\nInt x = add(1, 2);\nInt y = add(3, 4);\n";
        String uri = "file:///tmp/hadra-test/sem.hl";
        server.didOpen(new org.eclipse.lsp4j.DidOpenTextDocumentParams(
                new org.eclipse.lsp4j.TextDocumentItem(uri, "hl", 1, text)));
        org.eclipse.lsp4j.TextDocumentIdentifier id = new org.eclipse.lsp4j.TextDocumentIdentifier(uri);

        org.eclipse.lsp4j.SemanticTokens full = server.semanticTokensFull(new org.eclipse.lsp4j.SemanticTokensParams(id)).get();
        assertNotNull(full.getResultId());
        assertFalse(full.getData().isEmpty());

        // range: only tokens of the first line
        org.eclipse.lsp4j.SemanticTokens first = server.semanticTokensRange(new org.eclipse.lsp4j.SemanticTokensRangeParams(
                id, new org.eclipse.lsp4j.Range(new org.eclipse.lsp4j.Position(0, 0), new org.eclipse.lsp4j.Position(1, 0)))).get();
        int line = 0;
        for (int i = 0; i < first.getData().size(); i += 5) {
            line += first.getData().get(i);
        }
        assertEquals(0, line, "no token after line 0");
        assertTrue(first.getData().size() < full.getData().size());

        // delta after an edit: applying it to the previous data gives the new full data
        String edited = text.replace("add(3, 4)", "add(30, 4)");
        server.didChange(new org.eclipse.lsp4j.DidChangeTextDocumentParams(
                new org.eclipse.lsp4j.VersionedTextDocumentIdentifier(uri, 2),
                List.of(new org.eclipse.lsp4j.TextDocumentContentChangeEvent(edited))));
        Either<org.eclipse.lsp4j.SemanticTokens, org.eclipse.lsp4j.SemanticTokensDelta> delta = server.semanticTokensFullDelta(
                new org.eclipse.lsp4j.SemanticTokensDeltaParams(id, full.getResultId())).get();
        assertTrue(delta.isRight(), "known previous result: a delta");
        org.eclipse.lsp4j.SemanticTokens now = server.semanticTokensFull(new org.eclipse.lsp4j.SemanticTokensParams(id)).get();
        assertEquals(now.getData(), applyDelta(full.getData(), delta.getRight()));
        // unknown previous result id: the full tokens
        assertTrue(server.semanticTokensFullDelta(new org.eclipse.lsp4j.SemanticTokensDeltaParams(id, "nope")).get().isLeft());
    }

    @Test
    void changesOutsideTheEditorRefreshOpenDocuments(@TempDir Path dir) throws Exception {
        Project p = new Project(dir);
        String text = "def package com.other;\n\nfun Void m() {\n    Gadget g = Gadget();\n}\n";
        TextDocument doc = p.write("com/other/A.hl", text);

        List<org.eclipse.lsp4j.PublishDiagnosticsParams> published = new CopyOnWriteArrayList<>();
        List<String> registrations = new CopyOnWriteArrayList<>();
        org.eclipse.lsp4j.services.LanguageClient client = (org.eclipse.lsp4j.services.LanguageClient) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{org.eclipse.lsp4j.services.LanguageClient.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("publishDiagnostics")) {
                        published.add((org.eclipse.lsp4j.PublishDiagnosticsParams) args[0]);
                    } else if (method.getName().equals("registerCapability")) {
                        for (org.eclipse.lsp4j.Registration r : ((org.eclipse.lsp4j.RegistrationParams) args[0]).getRegistrations()) {
                            registrations.add(r.getMethod());
                        }
                        return java.util.concurrent.CompletableFuture.completedFuture(null);
                    }
                    return null;
                });
        HadraLspServer server = new HadraLspServer("test");
        server.connect(client);
        org.eclipse.lsp4j.InitializeParams init = new org.eclipse.lsp4j.InitializeParams();
        org.eclipse.lsp4j.WorkspaceClientCapabilities ws = new org.eclipse.lsp4j.WorkspaceClientCapabilities();
        org.eclipse.lsp4j.DidChangeWatchedFilesCapabilities watch = new org.eclipse.lsp4j.DidChangeWatchedFilesCapabilities();
        watch.setDynamicRegistration(true);
        ws.setDidChangeWatchedFiles(watch);
        org.eclipse.lsp4j.ClientCapabilities caps = new org.eclipse.lsp4j.ClientCapabilities();
        caps.setWorkspace(ws);
        init.setCapabilities(caps);
        server.initialize(init).get();
        server.initialized(new org.eclipse.lsp4j.InitializedParams());
        assertEquals(List.of("workspace/didChangeWatchedFiles"), registrations);

        server.didOpen(new org.eclipse.lsp4j.DidOpenTextDocumentParams(
                new org.eclipse.lsp4j.TextDocumentItem(doc.uri(), "hl", 1, text)));
        org.eclipse.lsp4j.PublishDiagnosticsParams before = published.get(published.size() - 1);
        assertFalse(before.getDiagnostics().isEmpty(), "Gadget does not exist yet");

        // another tool creates the missing type on disk
        TextDocument gadget = p.write("com/other/Gadget.hl", "def package com.other;\n\ntype Gadget() {\n}\n");
        server.didChangeWatchedFiles(new org.eclipse.lsp4j.DidChangeWatchedFilesParams(List.of(
                new org.eclipse.lsp4j.FileEvent(gadget.uri(), org.eclipse.lsp4j.FileChangeType.Created))));
        org.eclipse.lsp4j.PublishDiagnosticsParams after = published.get(published.size() - 1);
        assertEquals(doc.uri(), after.getUri());
        assertTrue(after.getDiagnostics().isEmpty(), after.getDiagnostics().toString());
    }

    @Test
    void serverAdvertisesPhase3Capabilities() throws Exception {
        org.eclipse.lsp4j.ServerCapabilities caps = new HadraLspServer("test")
                .initialize(new org.eclipse.lsp4j.InitializeParams()).get().getCapabilities();
        assertTrue(caps.getDocumentRangeFormattingProvider().getLeft());
        assertTrue(caps.getInlayHintProvider().getLeft());
        org.eclipse.lsp4j.SemanticTokensWithRegistrationOptions semantic = caps.getSemanticTokensProvider();
        assertTrue(semantic.getRange().getLeft());
        assertTrue(semantic.getFull().getRight().getDelta());
    }
}
