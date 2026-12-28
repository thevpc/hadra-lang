package net.hl.lsp.api;

import java.util.List;

public interface SemanticTokensSupport {
    List<SemanticToken> semanticTokens(TextDocument document);
}
