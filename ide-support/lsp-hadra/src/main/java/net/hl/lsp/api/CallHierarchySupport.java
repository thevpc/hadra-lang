package net.hl.lsp.api;

import java.util.List;

public interface CallHierarchySupport {

    List<CallItem> prepareCallHierarchy(TextDocument document, Position position);

    /** @param document the document of {@code item} */
    List<CallEdge> incomingCalls(TextDocument document, CallItem item);

    /** @param document the document of {@code item} */
    List<CallEdge> outgoingCalls(TextDocument document, CallItem item);
}
