package net.hl.lsp.api;

import java.util.List;

public record SignatureHelpResult(List<Signature> signatures, int activeSignature, int activeParameter) {

    /** @param label full label, e.g. {@code get(Int d)}; @param parameters labels, each a substring of the label */
    public record Signature(String label, List<String> parameters) {
    }
}
