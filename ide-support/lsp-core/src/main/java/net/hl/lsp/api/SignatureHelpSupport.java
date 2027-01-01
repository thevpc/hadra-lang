package net.hl.lsp.api;

public interface SignatureHelpSupport {

    /** @return null when the position is not inside a call argument list */
    SignatureHelpResult signatureHelp(TextDocument document, Position position);
}
