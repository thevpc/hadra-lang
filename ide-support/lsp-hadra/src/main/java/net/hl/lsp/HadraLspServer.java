package net.hl.lsp;

import net.hl.lsp.api.ColorInformation;
import net.hl.lsp.api.ColorPresentation;
import net.hl.lsp.api.ColorPresentationSupport;
import net.hl.lsp.api.ColorValue;
import net.hl.lsp.api.CompletionSupport;
import net.hl.lsp.api.DefinitionSupport;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.DocumentColorSupport;
import net.hl.lsp.api.DocumentSymbol;
import net.hl.lsp.api.FormatSupport;
import net.hl.lsp.api.FormattingSupport;
import net.hl.lsp.api.HoverSupport;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.ReferenceSupport;
import net.hl.lsp.api.RenameSupport;
import net.hl.lsp.api.SemanticToken;
import net.hl.lsp.api.SemanticTokenLegend;
import net.hl.lsp.api.SemanticTokensSupport;
import net.hl.lsp.api.SymbolSupport;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import org.eclipse.lsp4j.ColorPresentationParams;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionList;
import org.eclipse.lsp4j.CompletionOptions;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DefinitionParams;
import org.eclipse.lsp4j.DidChangeConfigurationParams;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidChangeWatchedFilesParams;
import org.eclipse.lsp4j.DidCloseTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DidSaveTextDocumentParams;
import org.eclipse.lsp4j.DocumentColorParams;
import org.eclipse.lsp4j.DocumentFormattingParams;
import org.eclipse.lsp4j.DocumentSymbolParams;
import org.eclipse.lsp4j.FormattingOptions;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.HoverParams;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.InitializeResult;
import org.eclipse.lsp4j.InitializedParams;
import org.eclipse.lsp4j.LocationLink;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.PublishDiagnosticsParams;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.ReferenceParams;
import org.eclipse.lsp4j.RenameParams;
import org.eclipse.lsp4j.SemanticTokens;
import org.eclipse.lsp4j.SemanticTokensLegend;
import org.eclipse.lsp4j.SemanticTokensParams;
import org.eclipse.lsp4j.SemanticTokensWithRegistrationOptions;
import org.eclipse.lsp4j.ServerCapabilities;
import org.eclipse.lsp4j.ServerInfo;
import org.eclipse.lsp4j.SymbolInformation;
import org.eclipse.lsp4j.TextDocumentContentChangeEvent;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.TextDocumentSyncKind;
import org.eclipse.lsp4j.TextDocumentSyncOptions;
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.services.LanguageClient;
import org.eclipse.lsp4j.services.LanguageServer;
import org.eclipse.lsp4j.services.TextDocumentService;
import org.eclipse.lsp4j.services.WorkspaceService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public final class HadraLspServer implements LanguageServer, TextDocumentService, WorkspaceService {

    private final List<FormatSupport> supports = List.of(new HadraFormatSupport());

    private boolean has(Class<?> kind) {
        for (FormatSupport s : supports) {
            if (kind.isInstance(s)) {
                return true;
            }
        }
        return false;
    }

    private List<FormatSupport> supportsFor(TextDocument document) {
        String lang = document == null ? null : document.languageId();
        if (lang != null && !"hl".equals(lang) && !"hadra".equals(lang) && !"hadra-lang".equals(lang) && !"text/x-hl".equals(lang)) {
            return Collections.emptyList();
        }
        return supports;
    }

    private void disable(FormatSupport support, Throwable error) {
        System.err.println("[hadra-lsp] support failed: " + error);
    }

    private final String serverVersion;
    private final Map<String, TextDocument> documents = new ConcurrentHashMap<>();
    private volatile LanguageClient client;
    private volatile Runnable exitHandler = () -> {
    };
    private volatile boolean shutdownRequested;

    public HadraLspServer(String serverVersion) {
        this.serverVersion = serverVersion;
    }

    public void connect(LanguageClient client) {
        this.client = client;
    }

    public void setExitHandler(Runnable exitHandler) {
        this.exitHandler = exitHandler == null ? () -> {
        } : exitHandler;
    }

    public boolean isShutdownRequested() {
        return shutdownRequested;
    }

    @Override
    public CompletableFuture<InitializeResult> initialize(InitializeParams params) {
        ServerCapabilities capabilities = new ServerCapabilities();
        TextDocumentSyncOptions sync = new TextDocumentSyncOptions();
        sync.setOpenClose(true);
        sync.setChange(TextDocumentSyncKind.Full);
        capabilities.setTextDocumentSync(sync);
        if (has(CompletionSupport.class)) {
            CompletionOptions completion = new CompletionOptions();
            completion.setTriggerCharacters(List.of("@", ".", ":", "$"));
            capabilities.setCompletionProvider(completion);
        }
        if (has(HoverSupport.class)) {
            capabilities.setHoverProvider(true);
        }
        if (has(SymbolSupport.class)) {
            capabilities.setDocumentSymbolProvider(true);
        }
        if (has(DefinitionSupport.class)) {
            capabilities.setDefinitionProvider(true);
        }
        if (has(ReferenceSupport.class)) {
            capabilities.setReferencesProvider(true);
        }
        if (has(RenameSupport.class)) {
            capabilities.setRenameProvider(true);
        }
        if (has(FormattingSupport.class)) {
            capabilities.setDocumentFormattingProvider(true);
        }
        if (has(SemanticTokensSupport.class)) {
            SemanticTokensLegend legend = new SemanticTokensLegend(
                    SemanticTokenLegend.TOKEN_TYPES, SemanticTokenLegend.TOKEN_MODIFIERS);
            SemanticTokensWithRegistrationOptions semantic = new SemanticTokensWithRegistrationOptions(legend);
            semantic.setFull(true);
            capabilities.setSemanticTokensProvider(semantic);
        }
        if (has(DocumentColorSupport.class)) {
            capabilities.setColorProvider(true);
        }
        InitializeResult result = new InitializeResult(capabilities, new ServerInfo("hadra-lang", serverVersion));
        return CompletableFuture.completedFuture(result);
    }

    @Override
    public void initialized(InitializedParams params) {
        // The client is ready; no server-to-client registration is needed.
    }

    @Override
    public CompletableFuture<Object> shutdown() {
        shutdownRequested = true;
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void exit() {
        exitHandler.run();
    }

    @Override
    public TextDocumentService getTextDocumentService() {
        return this;
    }

    @Override
    public WorkspaceService getWorkspaceService() {
        return this;
    }

    @Override
    public void didChangeConfiguration(DidChangeConfigurationParams params) {
        // Configuration is read at startup; a restart applies changes.
    }

    @Override
    public void didChangeWatchedFiles(DidChangeWatchedFilesParams params) {
        // No file watching is required by the host itself.
    }

    @Override
    public void didOpen(DidOpenTextDocumentParams params) {
        TextDocumentItem item = params.getTextDocument();
        TextDocument document = new TextDocument(item.getUri(), item.getLanguageId(), item.getVersion(), item.getText());
        documents.put(item.getUri(), document);
        publishDiagnostics(document);
    }

    @Override
    public void didChange(DidChangeTextDocumentParams params) {
        VersionedTextDocumentIdentifier identifier = params.getTextDocument();
        if (identifier == null || identifier.getUri() == null) {
            return;
        }
        TextDocument current = documents.get(identifier.getUri());
        if (current == null) {
            return;
        }
        String text = current.text();
        int version = identifier.getVersion() == null ? current.version() : identifier.getVersion();
        for (TextDocumentContentChangeEvent change : params.getContentChanges()) {
            if (change == null || change.getText() == null) {
                continue;
            }
            if (change.getRange() == null) {
                text = change.getText();
            } else {
                TextDocument temp = new TextDocument(current.uri(), current.languageId(), version, text);
                int start = temp.offsetAt(LspConversions.fromLsp(change.getRange().getStart()));
                int end = temp.offsetAt(LspConversions.fromLsp(change.getRange().getEnd()));
                if (end < start) {
                    end = start;
                }
                text = text.substring(0, start) + change.getText() + text.substring(end);
            }
        }
        TextDocument updated = new TextDocument(current.uri(), current.languageId(), version, text);
        documents.put(updated.uri(), updated);
        publishDiagnostics(updated);
    }

    @Override
    public void didClose(DidCloseTextDocumentParams params) {
        String uri = params.getTextDocument().getUri();
        documents.remove(uri);
        LanguageClient currentClient = client;
        if (currentClient != null) {
            currentClient.publishDiagnostics(new PublishDiagnosticsParams(uri, Collections.emptyList()));
        }
    }

    @Override
    public void didSave(DidSaveTextDocumentParams params) {
        // Full sync is pushed by didChange; nothing to do on save.
    }

    private void publishDiagnostics(TextDocument document) {
        List<org.eclipse.lsp4j.Diagnostic> diagnostics = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            try {
                List<Diagnostic> found = support.diagnose(document);
                if (found != null) {
                    for (Diagnostic d : found) {
                        if (d != null) {
                            diagnostics.add(LspConversions.toLsp(d));
                        }
                    }
                }
            } catch (Throwable error) {
                disable(support, error);
            }
        }
        LanguageClient currentClient = client;
        if (currentClient != null) {
            currentClient.publishDiagnostics(new PublishDiagnosticsParams(document.uri(), diagnostics, document.version()));
        }
    }

    private TextDocument document(org.eclipse.lsp4j.TextDocumentIdentifier identifier) {
        return identifier == null ? null : documents.get(identifier.getUri());
    }

    @Override
    public CompletableFuture<Hover> hover(HoverParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(null);
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof HoverSupport hoverSupport) {
                try {
                    net.hl.lsp.api.Hover result = hoverSupport.hover(document, position);
                    if (result != null) {
                        return CompletableFuture.completedFuture(LspConversions.toLsp(result));
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Either<List<CompletionItem>, CompletionList>> completion(CompletionParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Either.forLeft(Collections.emptyList()));
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        List<CompletionItem> items = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof CompletionSupport completionSupport) {
                try {
                    List<net.hl.lsp.api.CompletionItem> found = completionSupport.complete(document, position);
                    if (found != null) {
                        for (net.hl.lsp.api.CompletionItem item : found) {
                            if (item != null) {
                                items.add(LspConversions.toLsp(item));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(Either.forLeft(items));
    }

    @Override
    public CompletableFuture<List<Either<SymbolInformation, org.eclipse.lsp4j.DocumentSymbol>>> documentSymbol(
            DocumentSymbolParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        List<Either<SymbolInformation, org.eclipse.lsp4j.DocumentSymbol>> symbols = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof SymbolSupport symbolSupport) {
                try {
                    List<DocumentSymbol> found = symbolSupport.documentSymbols(document);
                    if (found != null) {
                        for (DocumentSymbol symbol : found) {
                            if (symbol != null) {
                                symbols.add(Either.forRight(LspConversions.toLsp(symbol)));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(symbols);
    }

    @Override
    public CompletableFuture<Either<List<? extends org.eclipse.lsp4j.Location>, List<? extends LocationLink>>> definition(
            DefinitionParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Either.forLeft(Collections.emptyList()));
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        List<org.eclipse.lsp4j.Location> locations = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof DefinitionSupport definitionSupport) {
                try {
                    List<Location> found = definitionSupport.definition(document, position);
                    if (found != null) {
                        for (Location location : found) {
                            if (location != null) {
                                locations.add(LspConversions.toLsp(location));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(Either.forLeft(locations));
    }

    @Override
    public CompletableFuture<List<? extends org.eclipse.lsp4j.Location>> references(ReferenceParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        boolean includeDeclaration = params.getContext() != null && params.getContext().isIncludeDeclaration();
        List<org.eclipse.lsp4j.Location> locations = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof ReferenceSupport referenceSupport) {
                try {
                    List<Location> found = referenceSupport.references(document, position, includeDeclaration);
                    if (found != null) {
                        for (Location location : found) {
                            if (location != null) {
                                locations.add(LspConversions.toLsp(location));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(locations);
    }

    @Override
    public CompletableFuture<org.eclipse.lsp4j.WorkspaceEdit> rename(RenameParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(null);
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        boolean found = false;
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof RenameSupport renameSupport) {
                try {
                    WorkspaceEdit edit = renameSupport.rename(document, position, params.getNewName());
                    if (edit != null) {
                        found = true;
                        for (Map.Entry<String, List<TextEdit>> entry : edit.changes().entrySet()) {
                            changes.computeIfAbsent(entry.getKey(), k -> new ArrayList<>()).addAll(entry.getValue());
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        if (!found) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.completedFuture(LspConversions.toLsp(new WorkspaceEdit(changes)));
    }

    @Override
    public CompletableFuture<List<? extends org.eclipse.lsp4j.TextEdit>> formatting(DocumentFormattingParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        FormattingOptions options = params.getOptions();
        net.hl.lsp.api.FormattingOptions apiOptions = options == null
                ? net.hl.lsp.api.FormattingOptions.defaults()
                : new net.hl.lsp.api.FormattingOptions(options.getTabSize(), options.isInsertSpaces());
        List<org.eclipse.lsp4j.TextEdit> edits = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof FormattingSupport formattingSupport) {
                try {
                    List<TextEdit> found = formattingSupport.format(document, apiOptions);
                    if (found != null) {
                        for (TextEdit edit : found) {
                            if (edit != null) {
                                edits.add(LspConversions.toLsp(edit));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(edits);
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.ColorInformation>> documentColor(DocumentColorParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        List<org.eclipse.lsp4j.ColorInformation> colors = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof DocumentColorSupport colorSupport) {
                try {
                    List<ColorInformation> found = colorSupport.documentColors(document);
                    if (found != null) {
                        for (ColorInformation info : found) {
                            if (info != null) {
                                colors.add(LspConversions.toLsp(info));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(colors);
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.ColorPresentation>> colorPresentation(ColorPresentationParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null || params.getRange() == null || params.getColor() == null) {
            return CompletableFuture.completedFuture(Collections.emptyList());
        }
        net.hl.lsp.api.Range range = LspConversions.fromLsp(params.getRange());
        ColorValue color = LspConversions.fromLsp(params.getColor());
        List<org.eclipse.lsp4j.ColorPresentation> presentations = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof ColorPresentationSupport presentationSupport) {
                try {
                    List<ColorPresentation> found = presentationSupport.colorPresentations(document, range, color);
                    if (found != null) {
                        for (ColorPresentation presentation : found) {
                            if (presentation != null) {
                                presentations.add(LspConversions.toLsp(presentation));
                            }
                        }
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(presentations);
    }

    @Override
    public CompletableFuture<SemanticTokens> semanticTokensFull(SemanticTokensParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(new SemanticTokens(Collections.emptyList()));
        }
        List<SemanticToken> tokens = new ArrayList<>();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof SemanticTokensSupport semanticSupport) {
                try {
                    List<SemanticToken> found = semanticSupport.semanticTokens(document);
                    if (found != null) {
                        tokens.addAll(found);
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(new SemanticTokens(encodeSemanticTokens(document, tokens)));
    }

    private static List<Integer> encodeSemanticTokens(TextDocument document, List<SemanticToken> sourceTokens) {
        final class Encoded {
            final int line;
            final int start;
            final int length;
            final int type;
            final int modifiers;

            Encoded(int line, int start, int length, int type, int modifiers) {
                this.line = line;
                this.start = start;
                this.length = length;
                this.type = type;
                this.modifiers = modifiers;
            }
        }
        List<Encoded> encoded = new ArrayList<>();
        for (SemanticToken token : sourceTokens) {
            if (token == null || token.range() == null) {
                continue;
            }
            int type = SemanticTokenLegend.TOKEN_TYPES.indexOf(token.type());
            if (type < 0) {
                continue;
            }
            int modifiers = 0;
            for (String modifier : token.modifiers()) {
                int index = SemanticTokenLegend.TOKEN_MODIFIERS.indexOf(modifier);
                if (index >= 0) {
                    modifiers |= (1 << index);
                }
            }
            int startLine = token.range().start().line();
            int endLine = token.range().end().line();
            if (startLine == endLine) {
                int length = token.range().end().character() - token.range().start().character();
                if (length > 0) {
                    encoded.add(new Encoded(startLine, token.range().start().character(), length, type, modifiers));
                }
            } else {
                for (int line = startLine; line <= endLine; line++) {
                    if (line < 0 || line >= document.lineCount()) {
                        continue;
                    }
                    int startChar = line == startLine ? token.range().start().character() : 0;
                    int endChar = line == endLine
                            ? token.range().end().character()
                            : document.lineText(line).length();
                    int length = endChar - startChar;
                    if (length > 0) {
                        encoded.add(new Encoded(line, startChar, length, type, modifiers));
                    }
                }
            }
        }
        encoded.sort(Comparator.comparingInt((Encoded e) -> e.line).thenComparingInt(e -> e.start));
        List<Integer> data = new ArrayList<>(encoded.size() * 5);
        int previousLine = 0;
        int previousStart = 0;
        for (Encoded token : encoded) {
            int deltaLine = token.line - previousLine;
            int deltaStart = deltaLine == 0 ? token.start - previousStart : token.start;
            data.add(deltaLine);
            data.add(deltaStart);
            data.add(token.length);
            data.add(token.type);
            data.add(token.modifiers);
            previousLine = token.line;
            previousStart = token.start;
        }
        return data;
    }
}
