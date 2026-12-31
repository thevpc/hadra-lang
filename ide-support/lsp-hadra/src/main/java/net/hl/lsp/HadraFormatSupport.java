package net.hl.lsp;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.hl.compiler.lsp.HLSPCompiler;
import net.hl.compiler.module.HModuleBlock;
import net.hl.lsp.api.InlayHintInfo;
import net.hl.lsp.api.InlayHintSupport;
import net.hl.lsp.api.RangeFormattingSupport;
import net.hl.lsp.api.CallEdge;
import net.hl.lsp.api.CallHierarchySupport;
import net.hl.lsp.api.CallItem;
import net.hl.lsp.api.CodeActionItem;
import net.hl.lsp.api.FileRenameSupport;
import net.hl.lsp.api.FoldingRangeInfo;
import net.hl.lsp.api.FoldingSupport;
import net.hl.lsp.api.ImplementationSupport;
import net.hl.lsp.api.CodeActionSupport;
import net.hl.lsp.api.CompletionItem;
import net.hl.lsp.api.DocumentHighlightSupport;
import net.hl.lsp.api.SignatureHelpResult;
import net.hl.lsp.api.SignatureHelpSupport;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import net.hl.lsp.api.WorkspaceSymbolSupport;
import net.hl.lsp.api.CompletionItemKind;
import net.hl.lsp.api.CompletionSupport;
import net.hl.lsp.api.DefinitionSupport;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.DiagnosticSeverity;
import net.hl.lsp.api.DocumentSymbol;
import net.hl.lsp.api.FormatSupport;
import net.hl.lsp.api.FormattingOptions;
import net.hl.lsp.api.FormattingSupport;
import net.hl.lsp.api.Hover;
import net.hl.lsp.api.HoverSupport;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.PrepareRename;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.ReferenceSupport;
import net.hl.lsp.api.RenameSupport;
import net.hl.lsp.api.SemanticToken;
import net.hl.lsp.api.SemanticTokensSupport;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.SymbolSupport;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;

/**
 * HadraLang (HL) support backed by {@link HLSPCompiler} (the Hadra compiler
 * AST, resolved elements and index). The LSP layer only converts compiler
 * results to LSP value types.
 */
public class HadraFormatSupport implements FormatSupport, SymbolSupport, DefinitionSupport,
        CompletionSupport, ReferenceSupport, RenameSupport, WorkspaceSymbolSupport, DocumentHighlightSupport,
        SignatureHelpSupport, CodeActionSupport, FoldingSupport, ImplementationSupport, CallHierarchySupport,
        FileRenameSupport, RangeFormattingSupport, InlayHintSupport, HoverSupport, SemanticTokensSupport,
        FormattingSupport {

    @Override
    public List<TextEdit> format(TextDocument document, FormattingOptions options) {
        if (document == null || document.text() == null || document.text().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            int tabSize = options == null ? 4 : Math.max(1, options.tabSize());
            boolean insertSpaces = options == null || options.insertSpaces();
            String formatted = HLSPCompiler.formatSource(HadraLanguageHolder.get(),
                    new HLSPCompiler.Source(document.uri(), document.text()),
                    tabSize, insertSpaces);
            if (formatted == null || formatted.equals(document.text())) {
                return Collections.emptyList();
            }
            return List.of(new TextEdit(range(document, 0, document.length()), formatted));
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<String> languageIds() {
        return List.of("hl", "hadra", "hadra-lang", "text/x-hl");
    }

    @Override
    public List<String> filePatterns() {
        return List.of("*.hl");
    }

    @Override
    public String displayName() {
        return "HadraLang";
    }

    static HLSPCompiler.Snapshot compile(TextDocument document, HadraProjectState state) {
        List<HLSPCompiler.Source> sources = new ArrayList<>();
        if (state != null && !isModuleDescriptor(document)) {
            // the descriptor gives the module its identity (group, package of the module class): the compile of a
            // file must see it as the build does, or the types of the other files do not resolve. Only the identity
            // goes in: the dependencies are the build's business and resolving them is not the editor's
            if (state.v1Module() && state.rootDir() != null) {
                java.nio.file.Path descriptor = state.rootDir().resolve("module.hl");
                try {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("def\\s+module\\s+(\"[^\"]*\")")
                            .matcher(java.nio.file.Files.readString(descriptor));
                    if (m.find()) {
                        sources.add(new HLSPCompiler.Source(descriptor.toUri().toString(), "def module " + m.group(1) + " {\n}\n"));
                    }
                } catch (java.io.IOException ex) {
                    // an unreadable descriptor is the same as none
                }
            }
            for (HadraProjectState.ProjectFile pf : state.projectFiles(document)) {
                if (pf.uri != null && !pf.uri.equals(document.uri())) {
                    sources.add(new HLSPCompiler.Source(pf.uri, pf.document.text()));
                }
            }
        }
        sources.add(new HLSPCompiler.Source(document.uri(), document.text()));
        String rootId = state == null ? document.uri() : state.rootId();
        boolean forceV1 = state != null && state.v1Module();
        return HadraSnapshotCache.getOrCompile(rootId, sources, forceV1);
    }

    /**
     * Workspace/module build descriptors (`module.hl` with a `def module`
     * block) are build metadata, not compilable Hadra source units. The code
     * stages cannot validate them yet (dependencies/coordinates are not code),
     * so they are excluded from compiler analysis instead of producing false
     * diagnostics at descriptor offsets. Module LSP support can be added on
     * top of {@code HModuleBlock} later without changing this boundary.
     */
    private static boolean isModuleDescriptor(TextDocument document) {
        if (document == null || document.uri() == null) {
            return false;
        }
        String uri = document.uri();
        int slash = Math.max(uri.lastIndexOf('/'), uri.lastIndexOf('\\'));
        String name = slash >= 0 ? uri.substring(slash + 1) : uri;
        if (name.equalsIgnoreCase("module.hl")) {
            return true;
        }
        return false;
    }

    @Override
    public List<Diagnostic> diagnose(TextDocument document) {
        String text = document == null ? "" : document.text();
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            List<HLSPCompiler.Diagnostic> raw = HLSPCompiler.diagnoseModule(
                    new HLSPCompiler.Source(document.uri(), text));
            return toDiagnostics(document, raw);
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            return toDiagnostics(document, snapshot.diagnosticsFor(document.uri()));
        } catch (Throwable error) {
            String message = error.getMessage();
            if (message == null || message.isBlank()) {
                message = error.getClass().getName();
            }
            Diagnostic failure = new Diagnostic(document.range(0, Math.min(1, document.length())),
                    DiagnosticSeverity.ERROR, "HL_INTERNAL", "hadra-lang",
                    "HadraLang compiler failure: " + message);
            Diagnostic located = HadraEditing.refine(document, failure);
            // null: the dialect error is on a line of another file of the project
            return located == null ? Collections.emptyList() : List.of(located);
        }
    }

    private static List<Diagnostic> toDiagnostics(TextDocument document,
                                                 List<HLSPCompiler.Diagnostic> rawDiagnostics) {
        List<Diagnostic> diagnostics = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (HLSPCompiler.Diagnostic d : rawDiagnostics) {
            DiagnosticSeverity severity = d.error ? DiagnosticSeverity.ERROR : DiagnosticSeverity.WARNING;
            Range range = range(document, d.start, d.end);
            String code = d.code == null || d.code.isBlank() ? "HL_ERROR" : d.code;
            Diagnostic built = new Diagnostic(range, severity, code, "hadra-lang", d.message);
            if ("HL_INTERNAL".equals(code)) {
                built = HadraEditing.refine(document, built);
                if (built == null) {
                    continue;
                }
            }
            String key = built.severity() + "|" + built.range() + "|" + built.code() + "|" + built.message();
            if (seen.add(key)) {
                diagnostics.add(built);
            }
        }
        diagnostics.sort(Comparator
                .comparingInt((Diagnostic d) -> d.range().start().line())
                .thenComparingInt(d -> d.range().start().character())
                .thenComparing(Diagnostic::code)
                .thenComparing(Diagnostic::message));
        return diagnostics;
    }

    @Override
    public List<DocumentSymbol> documentSymbols(TextDocument document) {
        String text = document == null ? "" : document.text();
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            return toDocumentSymbols(document,
                    HLSPCompiler.moduleSymbols(new HLSPCompiler.Source(document.uri(), text)));
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            return toDocumentSymbols(document, snapshot.documentSymbols(document.uri()));
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static List<DocumentSymbol> toDocumentSymbols(TextDocument document,
                                                          List<HLSPCompiler.Symbol> symbols) {
        try {
            Map<String, List<HLSPCompiler.Symbol>> children = new LinkedHashMap<>();
            Set<String> ids = new LinkedHashSet<>();
            for (HLSPCompiler.Symbol s : symbols) {
                ids.add(s.id);
            }
            List<HLSPCompiler.Symbol> roots = new ArrayList<>();
            for (HLSPCompiler.Symbol s : symbols) {
                if (s.parentId != null && ids.contains(s.parentId)) {
                    children.computeIfAbsent(s.parentId, k -> new ArrayList<>()).add(s);
                } else {
                    roots.add(s);
                }
            }
            roots.sort(Comparator.comparingInt((HLSPCompiler.Symbol s) -> s.selectionStart));
            List<DocumentSymbol> result = new ArrayList<>();
            for (HLSPCompiler.Symbol root : roots) {
                result.add(toDocumentSymbol(document, root, children));
            }
            return result;
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static DocumentSymbol toDocumentSymbol(TextDocument document, HLSPCompiler.Symbol symbol,
                                                   Map<String, List<HLSPCompiler.Symbol>> children) {
        List<DocumentSymbol> childSymbols = new ArrayList<>();
        List<HLSPCompiler.Symbol> nested = children.get(symbol.id);
        if (nested != null) {
            nested.sort(Comparator.comparingInt((HLSPCompiler.Symbol s) -> s.selectionStart));
            for (HLSPCompiler.Symbol child : nested) {
                childSymbols.add(toDocumentSymbol(document, child, children));
            }
        }
        Range range = range(document, symbol.start, symbol.end);
        Range selection = range(document, symbol.selectionStart, symbol.selectionEnd);
        return new DocumentSymbol(symbol.name, symbol.detail, symbolKind(symbol.kind),
                range, selection, childSymbols);
    }

    static SymbolKind symbolKind(String kind) {
        if (kind == null) {
            return SymbolKind.CLASS;
        }
        switch (kind) {
            case "module":
                return SymbolKind.MODULE;
            case "section":
                return SymbolKind.NAMESPACE;
            case "dependency":
            case "repository":
                return SymbolKind.MODULE;
            case "moduleReference":
                return SymbolKind.PACKAGE;
            case "property":
            case "info":
                return SymbolKind.PROPERTY;
            case "version":
                return SymbolKind.CONSTANT;
            case "maven":
                return SymbolKind.NAMESPACE;
            case "class":
                return SymbolKind.CLASS;
            case "interface":
                return SymbolKind.INTERFACE;
            case "enum":
                return SymbolKind.ENUM;
            case "struct":
                return SymbolKind.STRUCT;
            case "method":
            case "function":
                return SymbolKind.METHOD;
            case "constructor":
                return SymbolKind.CONSTRUCTOR;
            case "field":
                return SymbolKind.FIELD;
            case "enumMember":
                return SymbolKind.ENUM_MEMBER;
            case "variable":
            case "parameter":
                return SymbolKind.VARIABLE;
            case "typeParameter":
                return SymbolKind.TYPE_PARAMETER;
            default:
                return SymbolKind.CLASS;
        }
    }

    @Override
    public List<Location> definition(TextDocument document, Position position) {
        if (document == null || position == null) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            return moduleDefinition(document, position);
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            HLSPCompiler.Symbol target = snapshot.symbolAt(document.uri(), document.offsetAt(position));
            if (target == null) {
                return Collections.emptyList();
            }
            TextDocument targetDoc = documentFor(document, snapshot, target.sourceName);
            if (targetDoc == null) {
                return Collections.emptyList();
            }
            return List.of(new Location(target.sourceName,
                    range(targetDoc, target.selectionStart, target.selectionEnd)));
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static List<Location> moduleDefinition(TextDocument document, Position position) {
        try {
            Path file = pathOfUri(document.uri());
            if (file == null) {
                return Collections.emptyList();
            }
            Path currentDir = file.getParent();
            HLSPCompiler.Symbol symbol = HLSPCompiler.moduleSymbolAt(
                    new HLSPCompiler.Source(document.uri(), document.text()),
                    document.offsetAt(position));
            if (symbol == null) {
                return Collections.emptyList();
            }
            if ("moduleReference".equals(symbol.kind)) {
                String name = symbol.name;
                if (name == null || name.isEmpty() || name.startsWith("!")) {
                    return Collections.emptyList();
                }
                Path target = currentDir.resolve(name).normalize().resolve("module.hl");
                return moduleIdentityLocation(target, file);
            }
            if ("dependency".equals(symbol.kind) && symbol.name != null) {
                Path workspace = findWorkspaceRoot(currentDir, file);
                if (workspace == null) {
                    return Collections.emptyList();
                }
                List<Path> candidates = new ArrayList<>();
                try (var stream = Files.walk(workspace, 4)) {
                    stream.filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().equals("module.hl"))
                            .limit(200)
                            .forEach(candidates::add);
                } catch (IOException ex) {
                    return Collections.emptyList();
                }
                candidates.sort(Comparator.comparing(Path::toString));
                for (Path candidate : candidates) {
                    if (candidate.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) {
                        continue;
                    }
                    try {
                        String text = Files.readString(candidate, StandardCharsets.UTF_8);
                        HModuleBlock block = HModuleBlock.parseHeader(text);
                        if (block == null || block.identity == null) {
                            continue;
                        }
                        if (symbol.name.equals(block.identity.ga())) {
                            List<Location> locations = moduleIdentityLocation(candidate, file);
                            if (!locations.isEmpty()) {
                                return locations;
                            }
                        }
                    } catch (Throwable ignored) {
                        // skip unreadable or malformed sibling descriptor
                    }
                }
            }
            return Collections.emptyList();
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static Path findWorkspaceRoot(Path moduleDir, Path currentFile) {
        if (moduleDir == null) {
            return null;
        }
        Path cursor = moduleDir;
        for (int i = 0; i < 4 && cursor != null; i++) {
            Path descriptor = cursor.resolve("module.hl");
            if (Files.isRegularFile(descriptor)
                    && !descriptor.toAbsolutePath().normalize()
                    .equals(currentFile.toAbsolutePath().normalize())) {
                return cursor;
            }
            cursor = cursor.getParent();
        }
        return moduleDir;
    }

    private static List<Location> moduleIdentityLocation(Path candidate, Path currentFile) {
        if (candidate == null || !Files.isRegularFile(candidate)
                || candidate.toAbsolutePath().normalize()
                .equals(currentFile.toAbsolutePath().normalize())) {
            return Collections.emptyList();
        }
        try {
            String text = Files.readString(candidate, StandardCharsets.UTF_8);
            HModuleBlock block = HModuleBlock.parseHeader(text);
            if (block == null) {
                return Collections.emptyList();
            }
            int start = block.identityStart >= 0 ? block.identityStart : block.start;
            int end = block.identityEnd > start ? block.identityEnd : Math.min(text.length(), start + 1);
            String uri = candidate.toUri().toString();
            TextDocument target = new TextDocument(uri, "hl", 0, text);
            return List.of(new Location(uri, range(target, start, end)));
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static Path pathOfUri(String uri) {
        String path = HadraProjectState.pathOfUri(uri);
        if (path == null) {
            return null;
        }
        try {
            return Path.of(path);
        } catch (Throwable error) {
            return null;
        }
    }

    private static List<Location> moduleReferences(TextDocument document, Position position,
                                                  boolean includeDeclaration) {
        try {
            Path file = pathOfUri(document.uri());
            if (file == null) {
                return Collections.emptyList();
            }
            HLSPCompiler.Source source = new HLSPCompiler.Source(document.uri(), document.text());
            HLSPCompiler.Symbol symbol = HLSPCompiler.moduleSymbolAt(source, document.offsetAt(position));
            if (symbol == null) {
                return Collections.emptyList();
            }
            String targetGa = null;
            if ("dependency".equals(symbol.kind)) {
                targetGa = symbol.name;
            } else if ("module".equals(symbol.kind)) {
                HModuleBlock current = HModuleBlock.parseHeader(document.text());
                if (current != null && current.identity != null) {
                    targetGa = current.identity.ga();
                }
            } else if ("moduleReference".equals(symbol.kind)) {
                String name = symbol.name;
                if (name != null && !name.isEmpty() && !name.startsWith("!")) {
                    Path target = file.getParent().resolve(name).normalize().resolve("module.hl");
                    HModuleBlock targetBlock = parseModuleFile(target);
                    if (targetBlock != null && targetBlock.identity != null) {
                        targetGa = targetBlock.identity.ga();
                    }
                }
            }
            if (targetGa == null || targetGa.isEmpty()) {
                return Collections.emptyList();
            }
            Path workspace = findWorkspaceRoot(file.getParent(), file);
            if (workspace == null) {
                return Collections.emptyList();
            }
            List<Location> result = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            List<Path> candidates = new ArrayList<>();
            try (var stream = Files.walk(workspace, 4)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().equals("module.hl"))
                        .limit(200)
                        .forEach(candidates::add);
            } catch (IOException ex) {
                return Collections.emptyList();
            }
            candidates.sort(Comparator.comparing(Path::toString));
            List<Path> moduleFiles = new ArrayList<>(candidates);
            for (Path candidate : candidates) {
                String text;
                HModuleBlock block;
                try {
                    text = Files.readString(candidate, StandardCharsets.UTF_8);
                    block = HModuleBlock.parseHeader(text);
                } catch (Throwable ignored) {
                    continue;
                }
                if (block == null) {
                    continue;
                }
                if (includeDeclaration && block.identity != null
                        && targetGa.equals(block.identity.ga())) {
                    int start = block.identityStart >= 0 ? block.identityStart : block.start;
                    int end = block.identityEnd > start ? block.identityEnd
                            : Math.min(text.length(), start + 1);
                    addLocation(result, seen, candidate, text, start, end);
                }
                for (HModuleBlock.Dep dep : block.deps) {
                    if (dep.coordinate != null && targetGa.equals(dep.coordinate.ga())) {
                        addLocation(result, seen, candidate, text, dep.start, dep.end);
                    }
                }
                for (HModuleBlock.ModuleEntry entry : block.moduleEntries) {
                    if (entry.name == null || entry.name.isEmpty() || entry.name.startsWith("!")) {
                        continue;
                    }
                    Path target = candidate.getParent().resolve(entry.name).normalize().resolve("module.hl");
                    HModuleBlock targetBlock = parseModuleFile(target);
                    if (targetBlock != null && targetBlock.identity != null
                            && targetGa.equals(targetBlock.identity.ga())) {
                        addLocation(result, seen, candidate, text, entry.nameStart, entry.nameEnd);
                    }
                }
            }
            result.sort(Comparator
                    .comparing(Location::uri)
                    .thenComparingInt(l -> l.range().start().line())
                    .thenComparingInt(l -> l.range().start().character()));
            return result;
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static HModuleBlock parseModuleFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            return HModuleBlock.parseHeader(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Throwable error) {
            return null;
        }
    }

    private static void addLocation(List<Location> out, Set<String> seen, Path file, String text,
                                    int start, int end) {
        if (start < 0 || end <= start || start >= text.length()) {
            return;
        }
        int e = Math.min(end, text.length());
        String uri = file.toUri().toString();
        TextDocument doc = new TextDocument(uri, "hl", 0, text);
        Range range = range(doc, start, e);
        String key = uri + ":" + range.start().line() + ":" + range.start().character()
                + "-" + range.end().line() + ":" + range.end().character();
        if (seen.add(key)) {
            out.add(new Location(uri, range));
        }
    }

    @Override
    public List<Location> references(TextDocument document, Position position, boolean includeDeclaration) {
        if (document == null || position == null) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            return moduleReferences(document, position, includeDeclaration);
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            HLSPCompiler.Symbol target = snapshot.symbolAt(document.uri(), document.offsetAt(position));
            if (target == null) {
                return Collections.emptyList();
            }
            List<Location> locations = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(target.id, includeDeclaration)) {
                TextDocument occDoc = documentFor(document, snapshot, occ.sourceName);
                if (occDoc == null) {
                    continue;
                }
                Range range = range(occDoc, occ.start, occ.end);
                String key = occ.sourceName + ":" + range.start().line() + ":"
                        + range.start().character() + "-" + range.end().line() + ":"
                        + range.end().character();
                if (seen.add(key)) {
                    locations.add(new Location(occ.sourceName, range));
                }
            }
            locations.sort(Comparator
                    .comparing(Location::uri)
                    .thenComparingInt(l -> l.range().start().line())
                    .thenComparingInt(l -> l.range().start().character()));
            return locations;
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<net.hl.lsp.api.WorkspaceSymbolInfo> workspaceSymbols(String query, List<TextDocument> anchors) {
        try {
            List<TextDocument> files = new ArrayList<>();
            for (TextDocument a : anchors) {
                if (a != null && !isModuleDescriptor(a)) {
                    files.add(a);
                }
            }
            return HadraEditing.workspaceSymbols(query, files);
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<Range> documentHighlights(TextDocument document, Position position) {
        List<Range> out = new ArrayList<>();
        for (Location l : references(document, position, true)) {
            if (document.uri().equals(l.uri())) {
                out.add(l.range());
            }
        }
        return out;
    }

    @Override
    public SignatureHelpResult signatureHelp(TextDocument document, Position position) {
        if (document == null || position == null || isModuleDescriptor(document)) {
            return null;
        }
        try {
            return HadraEditing.signatureHelp(document, position);
        } catch (Throwable error) {
            return null;
        }
    }

    @Override
    public List<CodeActionItem> codeActions(TextDocument document, Range range, List<Diagnostic> diagnostics) {
        if (document == null || range == null || isModuleDescriptor(document)) {
            return Collections.emptyList();
        }
        try {
            return HadraEditing.codeActions(document, range, diagnostics == null ? diagnose(document) : diagnostics);
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<FoldingRangeInfo> foldingRanges(TextDocument document) {
        if (document == null) {
            return Collections.emptyList();
        }
        try {
            return HadraNavigation.folding(document);
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<Location> implementations(TextDocument document, Position position) {
        return guarded(document, position, () -> HadraNavigation.implementations(document, position));
    }

    @Override
    public List<Location> typeDefinitions(TextDocument document, Position position) {
        return guarded(document, position, () -> HadraNavigation.typeDefinitions(document, position));
    }

    private <T> List<T> guarded(TextDocument document, Position position, java.util.function.Supplier<List<T>> body) {
        if (document == null || position == null || isModuleDescriptor(document)) {
            return Collections.emptyList();
        }
        try {
            return body.get();
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<CallItem> prepareCallHierarchy(TextDocument document, Position position) {
        return guarded(document, position, () -> HadraNavigation.prepareCallHierarchy(document, position));
    }

    @Override
    public List<CallEdge> incomingCalls(TextDocument document, CallItem item) {
        return guarded(document, Position.of(0, 0), () -> HadraNavigation.incomingCalls(document, item));
    }

    @Override
    public List<CallEdge> outgoingCalls(TextDocument document, CallItem item) {
        return guarded(document, Position.of(0, 0), () -> HadraNavigation.outgoingCalls(document, item));
    }

    @Override
    public WorkspaceEdit willRenameFiles(Map<String, String> renames, List<TextDocument> anchors) {
        try {
            return HadraNavigation.willRenameFiles(renames, anchors);
        } catch (Throwable error) {
            return null;
        }
    }

    @Override
    public List<TextEdit> formatRange(TextDocument document, Range range, FormattingOptions options) {
        if (document == null || range == null) {
            return Collections.emptyList();
        }
        List<TextEdit> whole = format(document, options);
        if (whole.isEmpty()) {
            return whole;
        }
        String formatted = whole.get(0).newText();
        List<String> before = LineDiff.lines(document.text());
        List<String> after = LineDiff.lines(formatted);
        int first = range.start().line();
        int last = range.end().character() == 0 && range.end().line() > first
                ? range.end().line() - 1 : range.end().line();
        int[] starts = new int[before.size() + 1];
        for (int i = 0; i < before.size(); i++) {
            starts[i + 1] = starts[i] + before.get(i).length();
        }
        List<TextEdit> out = new ArrayList<>();
        for (LineDiff.Hunk h : LineDiff.diff(before, after)) {
            if (h.aStart() > last || Math.max(h.aEnd(), h.aStart() + 1) <= first) {
                continue;
            }
            StringBuilder replacement = new StringBuilder();
            for (int i = h.bStart(); i < h.bEnd(); i++) {
                replacement.append(after.get(i));
            }
            out.add(new TextEdit(document.range(starts[h.aStart()], starts[h.aEnd()]), replacement.toString()));
        }
        return out;
    }

    @Override
    public List<InlayHintInfo> inlayHints(TextDocument document, Range range) {
        if (document == null || range == null || isModuleDescriptor(document)) {
            return Collections.emptyList();
        }
        try {
            return HadraEditing.inlayHints(document, range);
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    @Override
    public PrepareRename prepareRename(TextDocument document, Position position) {
        if (document == null || position == null) {
            return null;
        }
        return HadraRename.prepare(document, position);
    }

    @Override
    public WorkspaceEdit rename(TextDocument document, Position position, String newName) {
        if (document == null || position == null) {
            return null;
        }
        return HadraRename.rename(document, position, newName);
    }

    @Override
    public Hover hover(TextDocument document, Position position) {
        if (document == null || position == null) {
            return null;
        }
        if (isModuleDescriptor(document)) {
            try {
                HLSPCompiler.Source source = new HLSPCompiler.Source(document.uri(), document.text());
                HLSPCompiler.Symbol symbol = HLSPCompiler.moduleSymbolAt(
                        source, document.offsetAt(position));
                if (symbol == null) {
                    return null;
                }
                String detail = symbol.detail == null || symbol.detail.isBlank()
                        ? symbol.name : symbol.detail;
                Range hoverRange = range(document, symbol.selectionStart, symbol.selectionEnd);
                return new Hover("```hadra\n" + detail + "\n```", hoverRange);
            } catch (Throwable error) {
                return null;
            }
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            int offset = document.offsetAt(position);
            HLSPCompiler.Occurrence occurrence = snapshot.occurrenceAt(document.uri(), offset);
            HLSPCompiler.Symbol target = snapshot.symbolAt(document.uri(), offset);
            if (target == null) {
                return null;
            }
            StringBuilder md = new StringBuilder();
            md.append("```hadra\n");
            if (target.detail == null || target.detail.isEmpty()) {
                md.append(target.name);
            } else {
                md.append(target.detail);
            }
            md.append("\n```");
            if (target.ownerType != null && !target.ownerType.isBlank()) {
                md.append("\n\nOwner: `").append(target.ownerType).append("`");
            }
            if (target.returnType != null && !target.returnType.isBlank()
                    && !"void".equals(target.returnType)) {
                md.append("\n\nType: `").append(target.returnType).append("`");
            }
            Range hoverRange = occurrence != null
                    ? range(document, occurrence.start, occurrence.end)
                    : wordRange(document, offset);
            return new Hover(md.toString(), hoverRange);
        } catch (Throwable error) {
            return null;
        }
    }

    @Override
    public List<SemanticToken> semanticTokens(TextDocument document) {
        if (document == null) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            try {
                List<SemanticToken> result = new ArrayList<>();
                for (HLSPCompiler.Token t : HLSPCompiler.moduleTokens(
                        new HLSPCompiler.Source(document.uri(), document.text()))) {
                    result.add(new SemanticToken(range(document, t.start, t.end), t.kind));
                }
                return result;
            } catch (Throwable error) {
                return Collections.emptyList();
            }
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            List<SemanticToken> result = new ArrayList<>();
            for (HLSPCompiler.Token token : snapshot.tokens(document.uri())) {
                String type = null;
                List<String> modifiers = Collections.emptyList();
                boolean identifier = "identifier".equals(token.kind);
                if (identifier || "keyword".equals(token.kind)) {
                    HLSPCompiler.Symbol symbol = snapshot.symbolAt(document.uri(), token.start);
                    if (symbol != null && "decorator".equals(symbol.kind)) {
                        HLSPCompiler.Occurrence occurrence =
                                snapshot.occurrenceAt(document.uri(), token.start);
                        if (occurrence != null && occurrence.start == token.start
                                && occurrence.end == token.end && occurrence.declaration) {
                            modifiers = List.of("declaration");
                        }
                        type = semanticType(symbol.kind);
                    } else if (identifier) {
                        HLSPCompiler.Occurrence occurrence =
                                snapshot.occurrenceAt(document.uri(), token.start);
                        if (symbol == null) {
                            continue;
                        }
                        if (occurrence != null && occurrence.start == token.start
                                && occurrence.end == token.end && occurrence.declaration) {
                            modifiers = List.of("declaration");
                        }
                        type = semanticType(symbol.kind);
                    }
                }
                if (type == null) {
                    switch (token.kind) {
                        case "keyword":
                        case "comment":
                        case "string":
                        case "number":
                        case "operator":
                        case "separator":
                            type = token.kind;
                            break;
                        default:
                            break;
                    }
                }
                if (type == null) {
                    continue;
                }
                Range range = range(document, token.start, token.end);
                result.add(new SemanticToken(range, type, modifiers));
            }
            return result;
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static String semanticType(String kind) {
        if (kind == null) {
            return "variable";
        }
        switch (kind) {
            case "class":
                return "class";
            case "interface":
                return "interface";
            case "enum":
                return "enum";
            case "struct":
                return "struct";
            case "method":
            case "constructor":
                return "method";
            case "function":
                return "function";
            case "type":
                return "type";
            case "decorator":
                return "decorator";
            case "keyword":
                return "keyword";
            case "package":
                return "namespace";
            case "field":
                return "property";
            case "enumMember":
                return "enumMember";
            case "parameter":
                return "parameter";
            case "typeParameter":
                return "typeParameter";
            case "variable":
                return "variable";
            default:
                return "variable";
        }
    }

    private static Range wordRange(TextDocument document, int offset) {
        String text = document.text();
        int at = Math.max(0, Math.min(offset, text.length()));
        int start = at;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        int end = at;
        while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
            end++;
        }
        return range(document, start, end);
    }

    @Override
    public List<CompletionItem> complete(TextDocument document, Position position) {
        if (document == null || position == null) {
            return Collections.emptyList();
        }
        if (isModuleDescriptor(document)) {
            try {
                HLSPCompiler.Source source = new HLSPCompiler.Source(document.uri(), document.text());
                Map<String, CompletionItem> result = new LinkedHashMap<>();
                for (HLSPCompiler.CompletionItem item : HLSPCompiler.completeModule(
                        source, document.offsetAt(position))) {
                    CompletionItem converted = new CompletionItem(item.label,
                            item.detail == null || item.detail.isEmpty() ? null : item.detail,
                            item.insertText == null || item.insertText.isEmpty() ? item.label : item.insertText,
                            completionKind(item.kind),
                            item.documentation == null || item.documentation.isEmpty() ? null : item.documentation);
                    result.putIfAbsent(converted.kind() + "|" + converted.label()
                            + "|" + converted.insertText(), converted);
                }
                return new ArrayList<>(result.values());
            } catch (Throwable error) {
                return Collections.emptyList();
            }
        }
        try {
            HadraProjectState state = HadraProjects.stateFor(document);
            HLSPCompiler.Snapshot snapshot = compile(document, state);
            Map<String, CompletionItem> result = new LinkedHashMap<>();
            for (HLSPCompiler.CompletionItem item : snapshot.complete(document.uri(), document.offsetAt(position))) {
                if (item == null || item.label == null || item.label.isEmpty()) {
                    continue;
                }
                CompletionItem converted = new CompletionItem(item.label,
                        item.detail == null || item.detail.isEmpty() ? null : item.detail,
                        item.insertText == null || item.insertText.isEmpty() ? item.label : item.insertText,
                        completionKind(item.kind),
                        item.documentation == null || item.documentation.isEmpty() ? null : item.documentation);
                result.putIfAbsent(converted.kind() + "|" + converted.label() + "|" + converted.insertText(), converted);
            }
            return new ArrayList<>(result.values());
        } catch (Throwable error) {
            return Collections.emptyList();
        }
    }

    private static CompletionItemKind completionKind(String kind) {
        if (kind == null) {
            return CompletionItemKind.TEXT;
        }
        switch (kind) {
            case "class":
            case "struct":
                return CompletionItemKind.CLASS;
            case "interface":
                return CompletionItemKind.INTERFACE;
            case "enum":
                return CompletionItemKind.ENUM;
            case "method":
            case "function":
                return CompletionItemKind.METHOD;
            case "constructor":
                return CompletionItemKind.CONSTRUCTOR;
            case "field":
                return CompletionItemKind.FIELD;
            case "enumMember":
                return CompletionItemKind.ENUM;
            case "variable":
            case "parameter":
            case "typeParameter":
                return CompletionItemKind.VARIABLE;
            case "keyword":
                return CompletionItemKind.KEYWORD;
            case "module":
            case "package":
                return CompletionItemKind.MODULE;
            default:
                return CompletionItemKind.TEXT;
        }
    }

    static TextDocument documentFor(TextDocument current, HLSPCompiler.Snapshot snapshot,
                                             String sourceName) {
        if (sourceName == null) {
            return null;
        }
        if (sourceName.equals(current.uri())) {
            return current;
        }
        String text = snapshot.sourceText(sourceName);
        return text == null ? null : new TextDocument(sourceName, "hl", 0, text);
    }

    private static Range range(TextDocument document, int start, int end) {
        int len = document.length();
        int s = Math.max(0, Math.min(start, len));
        int e = Math.max(s, Math.min(end, len));
        if (e <= s) {
            e = Math.min(len, s + 1);
            if (e <= s) {
                return document.range(0, 0);
            }
        }
        return document.range(s, e);
    }

    static boolean isValidIdentifier(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        char first = name.charAt(0);
        if (!(Character.isJavaIdentifierStart(first) || first == '$' || first == '_')) {
            return false;
        }
        for (int i = 1; i < name.length(); i++) {
            if (!(Character.isJavaIdentifierPart(name.charAt(i)) || name.charAt(i) == '$')) {
                return false;
            }
        }
        return !KEYWORDS.contains(name);
    }

    private static final Set<String> KEYWORDS = Set.of(
            "abstract", "break", "case", "catch", "class", "const", "continue", "constructor",
            "default", "do", "else", "enum", "extends", "false", "final", "finally", "for",
            "fun", "if", "implements", "import", "init", "instanceof", "interface", "is",
            "native", "new", "null", "operator", "package", "private", "protected", "public",
            "record", "return", "static", "strictfp", "struct", "super", "switch",
            "synchronized", "this", "throw", "transient", "true", "try", "val", "var",
            "void", "volatile", "while",
            "boolean", "byte", "char", "double", "float", "int", "long", "short"
    );
}
