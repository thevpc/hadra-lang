package net.hl.lsp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.hl.compiler.lsp.HLSPCompiler;
import net.hl.lsp.api.CallEdge;
import net.hl.lsp.api.CallItem;
import net.hl.lsp.api.FoldingRangeInfo;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.RenameException;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;

/** Folding, implementations, type definitions, call hierarchy and file move/rename edits. */
final class HadraNavigation {

    private static final Set<String> TYPE_KINDS = Set.of("class", "interface", "enum", "struct", "type");
    private static final Pattern PACKAGE_STATEMENT =
            Pattern.compile("^[ \\t]*(?:def[ \\t]+)?package[ \\t]+([\\w$.]+)[ \\t]*;", Pattern.MULTILINE);
    private static final Pattern IMPORT_LINE = Pattern.compile("^[ \\t]*import[ \\t][^;\\n]*;[ \\t]*$", Pattern.MULTILINE);

    private HadraNavigation() {
    }

    static TextDocument load(String uri) {
        String path = HadraProjectState.pathOfUri(uri);
        if (path == null) {
            return null;
        }
        try {
            return new TextDocument(uri, "hl", 0, Files.readString(Path.of(path), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ folding

    static List<FoldingRangeInfo> folding(TextDocument document) {
        String text = document.text();
        String m = HadraRename.mask(text);
        List<FoldingRangeInfo> out = new ArrayList<>();
        java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
        for (int i = 0; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '{') {
                open.push(i);
            } else if (c == '}' && !open.isEmpty()) {
                int startLine = document.positionAt(open.pop()).line();
                int closeLine = document.positionAt(i).line();
                int lineStart = document.lineStartOffset(closeLine);
                boolean ownLine = m.substring(lineStart, i).isBlank();
                int endLine = ownLine ? closeLine - 1 : closeLine;
                if (endLine > startLine) {
                    out.add(new FoldingRangeInfo(startLine, endLine, "region"));
                }
            }
        }
        Matcher comment = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL).matcher(text);
        while (comment.find()) {
            int s = document.positionAt(comment.start()).line();
            int e = document.positionAt(comment.end() - 1).line();
            if (e > s) {
                out.add(new FoldingRangeInfo(s, e, "comment"));
            }
        }
        Matcher imports = IMPORT_LINE.matcher(m);
        int firstLine = -1;
        int lastLine = -1;
        while (imports.find()) {
            int line = document.positionAt(imports.start()).line();
            if (firstLine >= 0 && line == lastLine + 1) {
                lastLine = line;
            } else {
                if (lastLine > firstLine) {
                    out.add(new FoldingRangeInfo(firstLine, lastLine, "imports"));
                }
                firstLine = line;
                lastLine = line;
            }
        }
        if (lastLine > firstLine && firstLine >= 0) {
            out.add(new FoldingRangeInfo(firstLine, lastLine, "imports"));
        }
        out.sort(java.util.Comparator.comparingInt(FoldingRangeInfo::startLine)
                .thenComparingInt(FoldingRangeInfo::endLine));
        return out;
    }

    // ------------------------------------------------------------------ implementations

    static List<Location> implementations(TextDocument document, Position position) {
        List<Location> out = new ArrayList<>();
        HadraRename.Target t = target(document, position);
        if (t == null) {
            return out;
        }
        HLSPCompiler.Snapshot snapshot = t.snapshot;
        HadraRename.Hierarchy h = new HadraRename.Hierarchy(snapshot);
        HLSPCompiler.Symbol sym = t.canon0;
        if (TYPE_KINDS.contains(sym.kind)) {
            Set<String> below = h.descendants(Set.of(sym.id));
            below.remove(sym.id);
            for (String id : below) {
                add(out, document, snapshot, HadraRename.byId(snapshot, id));
            }
        } else if ("method".equals(sym.kind) && sym.parentId != null) {
            Set<String> below = h.descendants(Set.of(sym.parentId));
            below.remove(sym.parentId);
            for (String id : h.overrideMembers(sym)) {
                HLSPCompiler.Symbol d = HadraRename.byId(snapshot, id);
                if (!id.equals(sym.id) && below.contains(d.parentId)) {
                    add(out, document, snapshot, d);
                }
            }
        }
        return out;
    }

    static List<Location> typeDefinitions(TextDocument document, Position position) {
        List<Location> out = new ArrayList<>();
        HadraRename.Target t = target(document, position);
        if (t == null) {
            return out;
        }
        HLSPCompiler.Snapshot snapshot = t.snapshot;
        HadraRename.Hierarchy h = new HadraRename.Hierarchy(snapshot);
        HLSPCompiler.Symbol sym = t.canon0;
        HLSPCompiler.Symbol type = null;
        if (TYPE_KINDS.contains(sym.kind)) {
            type = sym;
        } else {
            String name = h.typeNameOf(sym, document.text());
            if (name == null && ("method".equals(sym.kind) || "function".equals(sym.kind))) {
                name = sym.returnType;
            }
            if (name != null && !name.isEmpty()) {
                type = h.typeByName(name);
            }
        }
        if (type != null) {
            add(out, document, snapshot, type);
        }
        return out;
    }

    private static HadraRename.Target target(TextDocument document, Position position) {
        try {
            return HadraRename.resolve(document, document.offsetAt(position));
        } catch (RenameException library) {
            return null; // declared outside the project: nothing to navigate to
        }
    }

    private static void add(List<Location> out, TextDocument anchor, HLSPCompiler.Snapshot snapshot,
                            HLSPCompiler.Symbol d) {
        if (d == null || d.sourceName == null) {
            return;
        }
        TextDocument doc = HadraFormatSupport.documentFor(anchor, snapshot, d.sourceName);
        if (doc != null && d.selectionEnd <= doc.length()) {
            out.add(new Location(d.sourceName, doc.range(d.selectionStart, Math.max(d.selectionEnd, d.selectionStart + 1))));
        }
    }

    // ------------------------------------------------------------------ call hierarchy

    static List<CallItem> prepareCallHierarchy(TextDocument document, Position position) {
        HadraRename.Target t = target(document, position);
        if (t == null || !HadraRename.isCallable(t.canon0)) {
            return List.of();
        }
        CallItem item = item(document, t.snapshot, t.canon0);
        return item == null ? List.of() : List.of(item);
    }

    private static CallItem item(TextDocument anchor, HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol s) {
        TextDocument doc = s.sourceName == null ? null : HadraFormatSupport.documentFor(anchor, snapshot, s.sourceName);
        if (doc == null || s.end > doc.length()) {
            return null;
        }
        HLSPCompiler.Symbol owner = s.parentId == null ? null : HadraRename.byId(snapshot, s.parentId);
        return new CallItem(s.name, "method".equals(s.kind) ? SymbolKind.METHOD : SymbolKind.FUNCTION,
                owner == null ? null : owner.name, s.sourceName,
                doc.range(s.start, Math.max(s.end, s.start + 1)),
                doc.range(s.selectionStart, Math.max(s.selectionEnd, s.selectionStart + 1)));
    }

    private static HadraRename.Target targetOf(TextDocument document, CallItem item) {
        return target(document, item.selectionRange().start());
    }

    static List<CallEdge> incomingCalls(TextDocument document, CallItem item) {
        HadraRename.Target t = targetOf(document, item);
        if (t == null) {
            return List.of();
        }
        HLSPCompiler.Snapshot snapshot = t.snapshot;
        HadraRename.Hierarchy h = new HadraRename.Hierarchy(snapshot);
        Set<String> members = HadraRename.isCallable(t.canon0) && "method".equals(t.canon0.kind)
                ? h.overrideMembers(t.canon0) : Set.of(t.canon0.id);
        Map<String, CallEdge> byCaller = new LinkedHashMap<>();
        Map<String, List<Range>> ranges = new LinkedHashMap<>();
        for (HLSPCompiler.Occurrence occ : HadraRename.callableOccurrences(snapshot, h, members, t.canon0, false)) {
            HLSPCompiler.Symbol caller = enclosingCallable(snapshot, occ);
            TextDocument occDoc = HadraFormatSupport.documentFor(document, snapshot, occ.sourceName);
            if (caller == null || occDoc == null) {
                continue;
            }
            CallItem from = item(document, snapshot, caller);
            if (from == null) {
                continue;
            }
            byCaller.putIfAbsent(caller.id, new CallEdge(from, null));
            ranges.computeIfAbsent(caller.id, k -> new ArrayList<>()).add(occDoc.range(occ.start, occ.end));
        }
        List<CallEdge> out = new ArrayList<>();
        for (Map.Entry<String, CallEdge> e : byCaller.entrySet()) {
            out.add(new CallEdge(e.getValue().peer(), ranges.get(e.getKey())));
        }
        return out;
    }

    static List<CallEdge> outgoingCalls(TextDocument document, CallItem item) {
        HadraRename.Target t = targetOf(document, item);
        if (t == null || t.canon0.sourceName == null) {
            return List.of();
        }
        HLSPCompiler.Snapshot snapshot = t.snapshot;
        HadraRename.Hierarchy h = new HadraRename.Hierarchy(snapshot);
        HLSPCompiler.Symbol caller = t.canon0;
        TextDocument callerDoc = HadraFormatSupport.documentFor(document, snapshot, caller.sourceName);
        Map<String, HLSPCompiler.Symbol> callees = new LinkedHashMap<>();
        Map<String, List<Range>> ranges = new LinkedHashMap<>();
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (!HadraRename.isCallable(s)) {
                continue;
            }
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, false)) {
                if (!caller.sourceName.equals(occ.sourceName) || occ.start < caller.start || occ.end > caller.end
                        || callerDoc == null) {
                    continue;
                }
                HLSPCompiler.Symbol callee = HadraRename.canonical(snapshot, s);
                if (callee.sourceName == null || !HadraRename.isCallable(callee)) {
                    continue; // library call
                }
                if ("method".equals(callee.kind) && callee.parentId != null) {
                    callee = h.targetOf(occ, callee);
                }
                callees.putIfAbsent(callee.id, callee);
                ranges.computeIfAbsent(callee.id, k -> new ArrayList<>()).add(callerDoc.range(occ.start, occ.end));
            }
        }
        List<CallEdge> out = new ArrayList<>();
        for (Map.Entry<String, HLSPCompiler.Symbol> e : callees.entrySet()) {
            CallItem to = item(document, snapshot, e.getValue());
            if (to != null) {
                out.add(new CallEdge(to, ranges.get(e.getKey())));
            }
        }
        return out;
    }

    private static HLSPCompiler.Symbol enclosingCallable(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Occurrence occ) {
        HLSPCompiler.Symbol best = null;
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.sourceName != null && HadraRename.isCallable(s) && s.sourceName.equals(occ.sourceName)
                    && s.start <= occ.start && occ.end <= s.end && !(s.selectionStart == occ.start)
                    && (best == null || s.end - s.start < best.end - best.start)) {
                best = s;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ file moves and renames

    static WorkspaceEdit willRenameFiles(Map<String, String> renames, List<TextDocument> anchors) {
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : renames.entrySet()) {
            String oldUri = e.getKey();
            String newUri = e.getValue();
            if (!oldUri.endsWith(".hl") || !newUri.endsWith(".hl")
                    || oldUri.endsWith("/module.hl") || oldUri.equals(newUri)) {
                continue;
            }
            TextDocument doc = null;
            for (TextDocument a : anchors) {
                if (oldUri.equals(a.uri())) {
                    doc = a;
                }
            }
            if (doc == null) {
                doc = load(oldUri);
            }
            if (doc == null) {
                continue;
            }
            try {
                int oldSlash = oldUri.lastIndexOf('/');
                int newSlash = newUri.lastIndexOf('/');
                String oldBase = oldUri.substring(oldSlash + 1, oldUri.length() - 3);
                String newBase = newUri.substring(newSlash + 1, newUri.length() - 3);
                boolean sameDir = oldUri.substring(0, oldSlash).equals(newUri.substring(0, newSlash));
                WorkspaceEdit edit = sameDir ? renameType(doc, oldBase, newBase) : movePackage(doc, newUri, anchors);
                if (edit != null) {
                    for (Map.Entry<String, List<TextEdit>> c : edit.changes().entrySet()) {
                        changes.computeIfAbsent(c.getKey(), k -> new ArrayList<>()).addAll(c.getValue());
                    }
                }
            } catch (RenameException | IllegalArgumentException skipped) {
                // a refusal must not block the file operation: leave the sources as they are
            }
        }
        return new WorkspaceEdit(changes);
    }

    /** The file {@code Old.hl} became {@code New.hl}: the type {@code Old} follows. */
    private static WorkspaceEdit renameType(TextDocument doc, String oldBase, String newBase) {
        if (oldBase.equals(newBase) || !HadraFormatSupport.isValidIdentifier(newBase)) {
            return null;
        }
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(doc, HadraProjects.stateFor(doc));
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (doc.uri().equals(s.sourceName) && s.parentId == null && TYPE_KINDS.contains(s.kind)
                    && s.name.equals(oldBase)) {
                WorkspaceEdit rename = HadraRename.rename(doc, doc.positionAt(s.selectionStart), newBase);
                // the client moves the file itself
                return rename == null ? null : new WorkspaceEdit(rename.changes());
            }
        }
        return null;
    }

    /** The file moved to another directory: its package and the qualified uses of its types follow. */
    private static WorkspaceEdit movePackage(TextDocument doc, String newUri, List<TextDocument> anchors) {
        String masked = HadraRename.mask(doc.text());
        Matcher pm = PACKAGE_STATEMENT.matcher(masked);
        if (!pm.find()) {
            return null;
        }
        String oldPkg = pm.group(1);
        String newPkg = packageForDirectory(newUri);
        if (newPkg == null || newPkg.equals(oldPkg)) {
            return null;
        }
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        changes.put(doc.uri(), new ArrayList<>(List.of(new TextEdit(doc.range(pm.start(1), pm.end(1)), newPkg))));
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(doc, HadraProjects.stateFor(doc));
        List<String> types = new ArrayList<>();
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (doc.uri().equals(s.sourceName) && s.parentId == null && TYPE_KINDS.contains(s.kind)) {
                types.add(s.name);
            }
        }
        List<TextDocument> files = new ArrayList<>();
        for (HadraProjectState.ProjectFile pf : HadraProjects.stateFor(doc).projectFiles(doc)) {
            files.add(pf.document);
        }
        for (TextDocument a : anchors) {
            files.removeIf(f -> f.uri().equals(a.uri()));
            files.add(a);
        }
        for (TextDocument f : files) {
            if (f.uri().equals(doc.uri())) {
                continue;
            }
            String m = HadraRename.mask(f.text());
            List<TextEdit> edits = new ArrayList<>();
            for (String type : types) {
                Matcher um = Pattern.compile("(?<![\\w$.])" + Pattern.quote(oldPkg) + "(?=\\." + Pattern.quote(type) + "(?![\\w$]))")
                        .matcher(m);
                while (um.find()) {
                    edits.add(new TextEdit(f.range(um.start(), um.end()), newPkg));
                }
            }
            if (!edits.isEmpty()) {
                changes.put(f.uri(), edits);
            }
        }
        return new WorkspaceEdit(changes);
    }

    /** {@code .../src/main/hl/com/ex/A.hl} gives {@code com.ex}; null outside a source root. */
    static String packageForDirectory(String fileUri) {
        String marker = "/src/main/hl/";
        int i = fileUri.indexOf(marker);
        if (i < 0) {
            return null;
        }
        String rel = fileUri.substring(i + marker.length());
        int slash = rel.lastIndexOf('/');
        if (slash <= 0) {
            return null;
        }
        return rel.substring(0, slash).replace('/', '.');
    }
}
