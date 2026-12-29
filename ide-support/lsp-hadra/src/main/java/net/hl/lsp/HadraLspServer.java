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
import net.hl.lsp.api.CodeActionItem;
import net.hl.lsp.api.CodeActionSupport;
import net.hl.lsp.api.DocumentHighlightSupport;
import net.hl.lsp.api.CallEdge;
import net.hl.lsp.api.CallHierarchySupport;
import net.hl.lsp.api.CallItem;
import net.hl.lsp.api.FileRenameSupport;
import net.hl.lsp.api.FoldingRangeInfo;
import net.hl.lsp.api.FoldingSupport;
import net.hl.lsp.api.ImplementationSupport;
import net.hl.lsp.api.InlayHintInfo;
import net.hl.lsp.api.InlayHintSupport;
import net.hl.lsp.api.PrepareRename;
import net.hl.lsp.api.RangeFormattingSupport;
import net.hl.lsp.api.SignatureHelpResult;
import net.hl.lsp.api.SignatureHelpSupport;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import net.hl.lsp.api.WorkspaceSymbolSupport;
import net.hl.lsp.api.RenameException;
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
    private volatile boolean watchDynamically;
    private final Map<String, SemanticSnapshot> semanticSnapshots = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong semanticIds = new java.util.concurrent.atomic.AtomicLong();

    private record SemanticSnapshot(String resultId, List<Integer> data) {
    }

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
        org.eclipse.lsp4j.ClientCapabilities client = params == null ? null : params.getCapabilities();
        org.eclipse.lsp4j.WorkspaceClientCapabilities workspaceCaps = client == null ? null : client.getWorkspace();
        org.eclipse.lsp4j.DidChangeWatchedFilesCapabilities watch = workspaceCaps == null
                ? null : workspaceCaps.getDidChangeWatchedFiles();
        this.watchDynamically = watch != null && Boolean.TRUE.equals(watch.getDynamicRegistration());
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
            org.eclipse.lsp4j.RenameOptions renameOptions = new org.eclipse.lsp4j.RenameOptions();
            renameOptions.setPrepareProvider(true);
            capabilities.setRenameProvider(renameOptions);
        }
        if (has(WorkspaceSymbolSupport.class)) {
            capabilities.setWorkspaceSymbolProvider(true);
        }
        if (has(DocumentHighlightSupport.class)) {
            capabilities.setDocumentHighlightProvider(true);
        }
        if (has(SignatureHelpSupport.class)) {
            org.eclipse.lsp4j.SignatureHelpOptions signature = new org.eclipse.lsp4j.SignatureHelpOptions();
            signature.setTriggerCharacters(List.of("(", ","));
            capabilities.setSignatureHelpProvider(signature);
        }
        if (has(CodeActionSupport.class)) {
            org.eclipse.lsp4j.CodeActionOptions actions = new org.eclipse.lsp4j.CodeActionOptions(
                    List.of(org.eclipse.lsp4j.CodeActionKind.QuickFix,
                            org.eclipse.lsp4j.CodeActionKind.SourceOrganizeImports));
            capabilities.setCodeActionProvider(actions);
        }
        if (has(RangeFormattingSupport.class)) {
            capabilities.setDocumentRangeFormattingProvider(true);
        }
        if (has(InlayHintSupport.class)) {
            capabilities.setInlayHintProvider(true);
        }
        if (has(FoldingSupport.class)) {
            capabilities.setFoldingRangeProvider(true);
        }
        if (has(ImplementationSupport.class)) {
            capabilities.setImplementationProvider(true);
            capabilities.setTypeDefinitionProvider(true);
        }
        if (has(CallHierarchySupport.class)) {
            capabilities.setCallHierarchyProvider(true);
        }
        if (has(FileRenameSupport.class)) {
            org.eclipse.lsp4j.FileOperationOptions willRename = new org.eclipse.lsp4j.FileOperationOptions(
                    List.of(new org.eclipse.lsp4j.FileOperationFilter(
                            new org.eclipse.lsp4j.FileOperationPattern("**/*.hl"), "file")));
            org.eclipse.lsp4j.FileOperationsServerCapabilities operations =
                    new org.eclipse.lsp4j.FileOperationsServerCapabilities();
            operations.setWillRename(willRename);
            org.eclipse.lsp4j.WorkspaceServerCapabilities workspace =
                    new org.eclipse.lsp4j.WorkspaceServerCapabilities();
            workspace.setFileOperations(operations);
            capabilities.setWorkspace(workspace);
        }
        if (has(FormattingSupport.class)) {
            capabilities.setDocumentFormattingProvider(true);
        }
        if (has(SemanticTokensSupport.class)) {
            SemanticTokensLegend legend = new SemanticTokensLegend(
                    SemanticTokenLegend.TOKEN_TYPES, SemanticTokenLegend.TOKEN_MODIFIERS);
            SemanticTokensWithRegistrationOptions semantic = new SemanticTokensWithRegistrationOptions(legend);
            semantic.setFull(new org.eclipse.lsp4j.SemanticTokensServerFull(true));
            semantic.setRange(true);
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
        LanguageClient currentClient = client;
        if (watchDynamically && currentClient != null) {
            // project files change outside the editor (git, build tools, other editors)
            org.eclipse.lsp4j.FileSystemWatcher watcher = new org.eclipse.lsp4j.FileSystemWatcher(
                    Either.forLeft("**/*.hl"));
            currentClient.registerCapability(new org.eclipse.lsp4j.RegistrationParams(List.of(
                    new org.eclipse.lsp4j.Registration("hadra-watch", "workspace/didChangeWatchedFiles",
                            new org.eclipse.lsp4j.DidChangeWatchedFilesRegistrationOptions(List.of(watcher))))));
        }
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
        // Project sources are re-read from disk when their timestamp changes; what is left is to
        // refresh the diagnostics of open files, which may depend on the files that changed.
        boolean relevant = false;
        for (org.eclipse.lsp4j.FileEvent event : params.getChanges()) {
            if (event.getUri() != null && event.getUri().endsWith(".hl") && !documents.containsKey(event.getUri())) {
                relevant = true;
            }
        }
        if (relevant) {
            for (TextDocument open : new ArrayList<>(documents.values())) {
                publishDiagnostics(open);
            }
        }
    }

    @Override
    public void didOpen(DidOpenTextDocumentParams params) {
        TextDocumentItem item = params.getTextDocument();
        TextDocument document = new TextDocument(item.getUri(), item.getLanguageId(), item.getVersion(), item.getText());
        documents.put(item.getUri(), document);
        HadraProjectState.documentOpened(document);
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
        HadraProjectState.documentOpened(updated);
        publishDiagnostics(updated);
    }

    @Override
    public void didClose(DidCloseTextDocumentParams params) {
        String uri = params.getTextDocument().getUri();
        documents.remove(uri);
        semanticSnapshots.remove(uri);
        HadraProjectState.documentClosed(uri);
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
    public CompletableFuture<org.eclipse.lsp4j.jsonrpc.messages.Either3<org.eclipse.lsp4j.Range,
            org.eclipse.lsp4j.PrepareRenameResult, org.eclipse.lsp4j.PrepareRenameDefaultBehavior>>
            prepareRename(org.eclipse.lsp4j.PrepareRenameParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(null);
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof RenameSupport renameSupport) {
                try {
                    PrepareRename result = renameSupport.prepareRename(document, position);
                    if (result != null) {
                        return CompletableFuture.completedFuture(
                                org.eclipse.lsp4j.jsonrpc.messages.Either3.forSecond(
                                        new org.eclipse.lsp4j.PrepareRenameResult(
                                                LspConversions.toLsp(result.range()), result.placeholder())));
                    }
                } catch (RenameException refusal) {
                    return refused(refusal);
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        // null result: nothing renamable at this position
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<List<? extends org.eclipse.lsp4j.DocumentHighlight>> documentHighlight(
            org.eclipse.lsp4j.DocumentHighlightParams params) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.DocumentHighlight> out = new ArrayList<>();
        if (document != null) {
            net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof DocumentHighlightSupport highlights) {
                    try {
                        for (net.hl.lsp.api.Range range : highlights.documentHighlights(document, position)) {
                            out.add(new org.eclipse.lsp4j.DocumentHighlight(LspConversions.toLsp(range),
                                    org.eclipse.lsp4j.DocumentHighlightKind.Text));
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(out);
    }

    @Override
    public CompletableFuture<org.eclipse.lsp4j.SignatureHelp> signatureHelp(
            org.eclipse.lsp4j.SignatureHelpParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(null);
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof SignatureHelpSupport signatures) {
                try {
                    SignatureHelpResult result = signatures.signatureHelp(document, position);
                    if (result != null) {
                        List<org.eclipse.lsp4j.SignatureInformation> infos = new ArrayList<>();
                        for (SignatureHelpResult.Signature s : result.signatures()) {
                            org.eclipse.lsp4j.SignatureInformation info =
                                    new org.eclipse.lsp4j.SignatureInformation(s.label());
                            List<org.eclipse.lsp4j.ParameterInformation> parameters = new ArrayList<>();
                            for (String label : s.parameters()) {
                                parameters.add(new org.eclipse.lsp4j.ParameterInformation(label));
                            }
                            info.setParameters(parameters);
                            infos.add(info);
                        }
                        return CompletableFuture.completedFuture(new org.eclipse.lsp4j.SignatureHelp(
                                infos, result.activeSignature(), result.activeParameter()));
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<List<Either<org.eclipse.lsp4j.Command, org.eclipse.lsp4j.CodeAction>>> codeAction(
            org.eclipse.lsp4j.CodeActionParams params) {
        TextDocument document = document(params.getTextDocument());
        List<Either<org.eclipse.lsp4j.Command, org.eclipse.lsp4j.CodeAction>> out = new ArrayList<>();
        if (document == null) {
            return CompletableFuture.completedFuture(out);
        }
        net.hl.lsp.api.Range range = LspConversions.fromLsp(params.getRange());
        List<String> only = params.getContext() == null ? null : params.getContext().getOnly();
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof CodeActionSupport actions) {
                try {
                    for (CodeActionItem item : actions.codeActions(document, range, null)) {
                        if (only != null && !only.isEmpty() && only.stream().noneMatch(
                                o -> item.kind().equals(o) || item.kind().startsWith(o + "."))) {
                            continue;
                        }
                        org.eclipse.lsp4j.CodeAction action = new org.eclipse.lsp4j.CodeAction(item.title());
                        action.setKind(item.kind());
                        action.setEdit(LspConversions.toLsp(item.edit()));
                        if (item.diagnostic() != null) {
                            action.setDiagnostics(List.of(LspConversions.toLsp(item.diagnostic())));
                        }
                        out.add(Either.forRight(action));
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(out);
    }

    @Override
    public CompletableFuture<Either<List<? extends SymbolInformation>, List<? extends org.eclipse.lsp4j.WorkspaceSymbol>>> symbol(
            org.eclipse.lsp4j.WorkspaceSymbolParams params) {
        List<TextDocument> anchors = new ArrayList<>(documents.values());
        List<SymbolInformation> out = new ArrayList<>();
        for (FormatSupport support : supports) {
            if (support instanceof WorkspaceSymbolSupport workspace) {
                try {
                    for (WorkspaceSymbolInfo info : workspace.workspaceSymbols(params.getQuery(), anchors)) {
                        out.add(LspConversions.toLsp(info));
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(Either.forLeft(out));
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.FoldingRange>> foldingRange(
            org.eclipse.lsp4j.FoldingRangeRequestParams params) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.FoldingRange> out = new ArrayList<>();
        if (document != null) {
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof FoldingSupport folding) {
                    try {
                        for (FoldingRangeInfo r : folding.foldingRanges(document)) {
                            org.eclipse.lsp4j.FoldingRange range =
                                    new org.eclipse.lsp4j.FoldingRange(r.startLine(), r.endLine());
                            range.setKind(r.kind());
                            out.add(range);
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(out);
    }

    private CompletableFuture<Either<List<? extends org.eclipse.lsp4j.Location>, List<? extends LocationLink>>>
            locations(org.eclipse.lsp4j.TextDocumentPositionParams params, boolean implementations) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.Location> out = new ArrayList<>();
        if (document != null) {
            net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof ImplementationSupport navigation) {
                    try {
                        List<Location> found = implementations
                                ? navigation.implementations(document, position)
                                : navigation.typeDefinitions(document, position);
                        for (Location l : found) {
                            out.add(LspConversions.toLsp(l));
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(Either.forLeft(out));
    }

    @Override
    public CompletableFuture<Either<List<? extends org.eclipse.lsp4j.Location>, List<? extends LocationLink>>> implementation(
            org.eclipse.lsp4j.ImplementationParams params) {
        return locations(params, true);
    }

    @Override
    public CompletableFuture<Either<List<? extends org.eclipse.lsp4j.Location>, List<? extends LocationLink>>> typeDefinition(
            org.eclipse.lsp4j.TypeDefinitionParams params) {
        return locations(params, false);
    }

    /** An open document, or the file on disk (call hierarchy items can point into closed files). */
    private TextDocument documentOrDisk(String uri) {
        TextDocument open = documents.get(uri);
        return open != null ? open : HadraNavigation.load(uri);
    }

    private static org.eclipse.lsp4j.CallHierarchyItem toLsp(CallItem item) {
        org.eclipse.lsp4j.CallHierarchyItem out = new org.eclipse.lsp4j.CallHierarchyItem(
                item.name(), LspConversions.toLsp(item.kind()), item.uri(),
                LspConversions.toLsp(item.range()), LspConversions.toLsp(item.selectionRange()));
        out.setDetail(item.detail());
        return out;
    }

    private static CallItem fromLsp(org.eclipse.lsp4j.CallHierarchyItem item) {
        return new CallItem(item.getName(), net.hl.lsp.api.SymbolKind.METHOD, item.getDetail(), item.getUri(),
                LspConversions.fromLsp(item.getRange()), LspConversions.fromLsp(item.getSelectionRange()));
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.CallHierarchyItem>> prepareCallHierarchy(
            org.eclipse.lsp4j.CallHierarchyPrepareParams params) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.CallHierarchyItem> out = new ArrayList<>();
        if (document != null) {
            net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof CallHierarchySupport calls) {
                    try {
                        for (CallItem item : calls.prepareCallHierarchy(document, position)) {
                            out.add(toLsp(item));
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(out);
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.CallHierarchyIncomingCall>> callHierarchyIncomingCalls(
            org.eclipse.lsp4j.CallHierarchyIncomingCallsParams params) {
        List<org.eclipse.lsp4j.CallHierarchyIncomingCall> out = new ArrayList<>();
        for (CallEdge edge : callEdges(params.getItem(), true)) {
            List<org.eclipse.lsp4j.Range> ranges = new ArrayList<>();
            edge.ranges().forEach(r -> ranges.add(LspConversions.toLsp(r)));
            out.add(new org.eclipse.lsp4j.CallHierarchyIncomingCall(toLsp(edge.peer()), ranges));
        }
        return CompletableFuture.completedFuture(out);
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.CallHierarchyOutgoingCall>> callHierarchyOutgoingCalls(
            org.eclipse.lsp4j.CallHierarchyOutgoingCallsParams params) {
        List<org.eclipse.lsp4j.CallHierarchyOutgoingCall> out = new ArrayList<>();
        for (CallEdge edge : callEdges(params.getItem(), false)) {
            List<org.eclipse.lsp4j.Range> ranges = new ArrayList<>();
            edge.ranges().forEach(r -> ranges.add(LspConversions.toLsp(r)));
            out.add(new org.eclipse.lsp4j.CallHierarchyOutgoingCall(toLsp(edge.peer()), ranges));
        }
        return CompletableFuture.completedFuture(out);
    }

    private List<CallEdge> callEdges(org.eclipse.lsp4j.CallHierarchyItem lspItem, boolean incoming) {
        List<CallEdge> out = new ArrayList<>();
        TextDocument document = lspItem == null ? null : documentOrDisk(lspItem.getUri());
        if (document == null) {
            return out;
        }
        CallItem item = fromLsp(lspItem);
        for (FormatSupport support : supportsFor(document)) {
            if (support instanceof CallHierarchySupport calls) {
                try {
                    out.addAll(incoming ? calls.incomingCalls(document, item) : calls.outgoingCalls(document, item));
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return out;
    }

    @Override
    public CompletableFuture<org.eclipse.lsp4j.WorkspaceEdit> willRenameFiles(
            org.eclipse.lsp4j.RenameFilesParams params) {
        Map<String, String> renames = new LinkedHashMap<>();
        for (org.eclipse.lsp4j.FileRename r : params.getFiles()) {
            renames.put(r.getOldUri(), r.getNewUri());
        }
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        for (FormatSupport support : supports) {
            if (support instanceof FileRenameSupport files) {
                try {
                    WorkspaceEdit edit = files.willRenameFiles(renames, new ArrayList<>(documents.values()));
                    if (edit != null) {
                        edit.changes().forEach((k, v) -> changes.computeIfAbsent(k, x -> new ArrayList<>()).addAll(v));
                    }
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        return CompletableFuture.completedFuture(
                changes.isEmpty() ? null : LspConversions.toLsp(new WorkspaceEdit(changes)));
    }

    @Override
    public CompletableFuture<org.eclipse.lsp4j.WorkspaceEdit> rename(RenameParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(null);
        }
        net.hl.lsp.api.Position position = LspConversions.fromLsp(params.getPosition());
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        Map<String, String> fileRenames = new LinkedHashMap<>();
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
                        fileRenames.putAll(edit.fileRenames());
                    }
                } catch (RenameException refusal) {
                    return refused(refusal);
                } catch (Throwable error) {
                    disable(support, error);
                }
            }
        }
        if (!found) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.completedFuture(
                LspConversions.toLsp(new WorkspaceEdit(changes, fileRenames)));
    }

    private static <T> CompletableFuture<T> refused(RenameException refusal) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(new org.eclipse.lsp4j.jsonrpc.ResponseErrorException(
                new org.eclipse.lsp4j.jsonrpc.messages.ResponseError(
                        org.eclipse.lsp4j.jsonrpc.messages.ResponseErrorCode.InvalidParams,
                        refusal.getMessage(), null)));
        return future;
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

    private List<SemanticToken> semanticTokensOf(TextDocument document) {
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
        return tokens;
    }

    @Override
    public CompletableFuture<SemanticTokens> semanticTokensFull(SemanticTokensParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(new SemanticTokens(Collections.emptyList()));
        }
        List<Integer> data = encodeSemanticTokens(document, semanticTokensOf(document));
        String resultId = String.valueOf(semanticIds.incrementAndGet());
        semanticSnapshots.put(document.uri(), new SemanticSnapshot(resultId, data));
        SemanticTokens result = new SemanticTokens(data);
        result.setResultId(resultId);
        return CompletableFuture.completedFuture(result);
    }

    @Override
    public CompletableFuture<Either<SemanticTokens, org.eclipse.lsp4j.SemanticTokensDelta>> semanticTokensFullDelta(
            org.eclipse.lsp4j.SemanticTokensDeltaParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(Either.forLeft(new SemanticTokens(Collections.emptyList())));
        }
        List<Integer> data = encodeSemanticTokens(document, semanticTokensOf(document));
        SemanticSnapshot previous = semanticSnapshots.get(document.uri());
        String resultId = String.valueOf(semanticIds.incrementAndGet());
        semanticSnapshots.put(document.uri(), new SemanticSnapshot(resultId, data));
        if (previous == null || !previous.resultId().equals(params.getPreviousResultId())) {
            SemanticTokens full = new SemanticTokens(data);
            full.setResultId(resultId);
            return CompletableFuture.completedFuture(Either.forLeft(full));
        }
        List<Integer> old = previous.data();
        int prefix = 0;
        while (prefix < old.size() && prefix < data.size() && old.get(prefix).equals(data.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < old.size() - prefix && suffix < data.size() - prefix
                && old.get(old.size() - 1 - suffix).equals(data.get(data.size() - 1 - suffix))) {
            suffix++;
        }
        List<org.eclipse.lsp4j.SemanticTokensEdit> edits = new ArrayList<>();
        if (prefix + suffix < old.size() || prefix + suffix < data.size()) {
            edits.add(new org.eclipse.lsp4j.SemanticTokensEdit(prefix, old.size() - prefix - suffix,
                    new ArrayList<>(data.subList(prefix, data.size() - suffix))));
        }
        return CompletableFuture.completedFuture(Either.forRight(
                new org.eclipse.lsp4j.SemanticTokensDelta(edits, resultId)));
    }

    @Override
    public CompletableFuture<SemanticTokens> semanticTokensRange(org.eclipse.lsp4j.SemanticTokensRangeParams params) {
        TextDocument document = document(params.getTextDocument());
        if (document == null) {
            return CompletableFuture.completedFuture(new SemanticTokens(Collections.emptyList()));
        }
        net.hl.lsp.api.Range range = LspConversions.fromLsp(params.getRange());
        int from = document.offsetAt(range.start());
        int to = document.offsetAt(range.end());
        List<SemanticToken> inside = new ArrayList<>();
        for (SemanticToken token : semanticTokensOf(document)) {
            int start = document.offsetAt(token.range().start());
            int end = document.offsetAt(token.range().end());
            if (end > from && start < to) {
                inside.add(token);
            }
        }
        return CompletableFuture.completedFuture(new SemanticTokens(encodeSemanticTokens(document, inside)));
    }

    @Override
    public CompletableFuture<List<? extends org.eclipse.lsp4j.TextEdit>> rangeFormatting(
            org.eclipse.lsp4j.DocumentRangeFormattingParams params) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.TextEdit> edits = new ArrayList<>();
        if (document != null) {
            FormattingOptions options = params.getOptions();
            net.hl.lsp.api.FormattingOptions apiOptions = options == null
                    ? net.hl.lsp.api.FormattingOptions.defaults()
                    : new net.hl.lsp.api.FormattingOptions(options.getTabSize(), options.isInsertSpaces());
            net.hl.lsp.api.Range range = LspConversions.fromLsp(params.getRange());
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof RangeFormattingSupport formatting) {
                    try {
                        for (TextEdit edit : formatting.formatRange(document, range, apiOptions)) {
                            edits.add(LspConversions.toLsp(edit));
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(edits);
    }

    @Override
    public CompletableFuture<List<org.eclipse.lsp4j.InlayHint>> inlayHint(org.eclipse.lsp4j.InlayHintParams params) {
        TextDocument document = document(params.getTextDocument());
        List<org.eclipse.lsp4j.InlayHint> out = new ArrayList<>();
        if (document != null) {
            net.hl.lsp.api.Range range = LspConversions.fromLsp(params.getRange());
            for (FormatSupport support : supportsFor(document)) {
                if (support instanceof InlayHintSupport hints) {
                    try {
                        for (InlayHintInfo info : hints.inlayHints(document, range)) {
                            org.eclipse.lsp4j.InlayHint hint = new org.eclipse.lsp4j.InlayHint(
                                    LspConversions.toLsp(info.position()), Either.forLeft(info.label()));
                            boolean parameter = "parameter".equals(info.kind());
                            hint.setKind(parameter ? org.eclipse.lsp4j.InlayHintKind.Parameter
                                    : org.eclipse.lsp4j.InlayHintKind.Type);
                            hint.setPaddingRight(parameter);
                            out.add(hint);
                        }
                    } catch (Throwable error) {
                        disable(support, error);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(out);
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
