package net.hl.lsp.api;

import java.util.List;

/** The other end of a call: its item and where the calls happen (in the caller's document). */
public record CallEdge(CallItem peer, List<Range> ranges) {
}
