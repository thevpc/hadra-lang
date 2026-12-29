package net.hl.lsp;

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
import net.hl.lsp.api.Position;
import net.hl.lsp.api.PrepareRename;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.RenameException;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;

/**
 * Rename refactoring on top of the compiler snapshot.
 *
 * <p>The snapshot resolves a use in another file to an <em>external</em> symbol (no source)
 * that is not linked to the declaration in the project. {@link #canonical} bridges the two by
 * owner type, name and arity, so a rename started from a use or from the declaration yields the
 * same edit. Packages are not modelled by the snapshot and are renamed textually.
 */
final class HadraRename {

    static final String E_INVALID_NAME = "HL-E-RENAME-INVALID-NAME";
    static final String E_CLASH = "HL-E-RENAME-CLASH";
    static final String E_LIBRARY = "HL-E-RENAME-LIBRARY";
    static final String E_OUTSIDE = "HL-E-RENAME-OUTSIDE-PROJECT";

    private static final Set<String> TYPE_KINDS = Set.of("class", "interface", "enum", "struct", "type");
    private static final Pattern PACKAGE_LINE =
            Pattern.compile("^[ \\t]*(?:def[ \\t]+)?package[ \\t]+([\\w$.]+)", Pattern.MULTILINE);
    private static final Pattern IMPORT_LINE =
            Pattern.compile("^[ \\t]*(?:def[ \\t]+)?import[ \\t]+([\\w$.]+)", Pattern.MULTILINE);

    private HadraRename() {
    }

    // ------------------------------------------------------------------ prepare

    static PrepareRename prepare(TextDocument document, Position position) {
        requireRenamableDocument(document);
        int offset = document.offsetAt(position);
        PackageRef pkg = packageAt(document.text(), offset);
        if (pkg != null) {
            return new PrepareRename(document.range(pkg.segStart, pkg.segEnd), pkg.segment);
        }
        Target target = resolve(document, offset);
        if (target == null) {
            return null;
        }
        return new PrepareRename(target.range, target.oldName);
    }

    // ------------------------------------------------------------------ rename

    static WorkspaceEdit rename(TextDocument document, Position position, String newName) {
        requireRenamableDocument(document);
        if (!HadraFormatSupport.isValidIdentifier(newName)) {
            throw new RenameException(E_INVALID_NAME, "'" + newName + "' is not a valid identifier");
        }
        int offset = document.offsetAt(position);
        PackageRef pkg = packageAt(document.text(), offset);
        if (pkg != null) {
            return renamePackage(document, pkg, newName);
        }
        Target target = resolve(document, offset);
        if (target == null) {
            return null;
        }
        if (newName.equals(target.oldName)) {
            return null;
        }
        Symbol canon = target.canon;
        boolean type = TYPE_KINDS.contains(canon.kind);
        if (type && Set.of("int", "long", "short", "byte", "char", "float", "double", "boolean", "void")
                .contains(newName.toLowerCase()) && newName.equals(newName.toLowerCase())) {
            throw new RenameException(E_INVALID_NAME, "'" + newName + "' is a primitive type name");
        }
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        Set<String> seen = new LinkedHashSet<>();
        List<HLSPCompiler.Symbol> group;
        if (isCallable(target.canon0)) {
            Hierarchy h = new Hierarchy(target.snapshot);
            Set<String> memberIds = h.overrideMembers(target.canon0);
            group = h.pool(target.canon0, memberIds);
            checkClash(target.snapshot, canon, group, newName);
            h.requireNoLibraryOverride(target.canon0, memberIds);
            for (HLSPCompiler.Occurrence occ : callableOccurrences(target.snapshot, h, memberIds, target.canon0, true)) {
                addEdit(document, target, changes, seen, occ, newName);
            }
        } else {
            group = groupOf(target.snapshot, canon);
            checkClash(target.snapshot, canon, group, newName);
            for (HLSPCompiler.Symbol member : group) {
                for (HLSPCompiler.Occurrence occ : target.snapshot.occurrencesOf(member.id, true)) {
                    addEdit(document, target, changes, seen, occ, newName);
                }
            }
            addNamedArgumentEdits(document, target, changes, seen, newName);
        }
        if (changes.isEmpty()) {
            return null;
        }
        Map<String, String> fileRenames = new LinkedHashMap<>();
        if (type && canon.parentId == null && canon.sourceName != null) {
            String uri = canon.sourceName;
            int slash = uri.lastIndexOf('/');
            String file = uri.substring(slash + 1);
            if (file.equals(target.oldName + ".hl")) {
                String newUri = uri.substring(0, slash + 1) + newName + ".hl";
                requireFree(newUri);
                fileRenames.put(uri, newUri);
            }
        }
        return new WorkspaceEdit(changes, fileRenames);
    }

    /**
     * Declarations (when asked) and call sites of a callable and the methods it overrides or is
     * overridden by. Call sites are attributed by receiver type, not by what the compiler guessed.
     */
    static List<HLSPCompiler.Occurrence> callableOccurrences(HLSPCompiler.Snapshot snapshot, Hierarchy h,
                                                             Set<String> memberIds, HLSPCompiler.Symbol canon,
                                                             boolean includeDeclarations) {
        List<HLSPCompiler.Occurrence> out = new ArrayList<>();
        if (includeDeclarations) {
            for (String id : memberIds) {
                for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(id, true)) {
                    if (occ.declaration) {
                        out.add(occ);
                    }
                }
            }
        }
        boolean receiverAware = "method".equals(canon.kind) && canon.parentId != null;
        List<HLSPCompiler.Symbol> pool = h.pool(canon, memberIds);
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (!isCallable(s) || !s.name.equals(canon.name) || !receiverAware && !pool.contains(s)) {
                continue;
            }
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, false)) {
                if (receiverAware ? h.isUseOfMembers(occ, s, memberIds, canon)
                        : isOverloadUse(snapshot, h, memberIds, canon, occ)) {
                    out.add(occ);
                }
            }
        }
        return out;
    }

    private static void addEdit(TextDocument document, Target target, Map<String, List<TextEdit>> changes,
                                Set<String> seen, HLSPCompiler.Occurrence occ, String newName) {
        if (!seen.add(occ.sourceName + ":" + occ.start)) {
            return;
        }
        TextDocument occDoc = HadraFormatSupport.documentFor(document, target.snapshot, occ.sourceName);
        if (occDoc == null || occ.end > occDoc.length()
                || !target.oldName.equals(occDoc.text().substring(occ.start, occ.end))) {
            return; // aliased or synthetic mapping: never produce a corrupt edit
        }
        changes.computeIfAbsent(occ.sourceName, k -> new ArrayList<>())
                .add(new TextEdit(occDoc.range(occ.start, occ.end), newName));
    }

    // ------------------------------------------------------------------ named arguments

    /**
     * {@code Foo(x = 1)}: the snapshot has no occurrence for the name of a named argument, so
     * renaming a primary-constructor field or a method parameter rewrites it at the call sites.
     */
    private static void addNamedArgumentEdits(TextDocument document, Target target,
                                              Map<String, List<TextEdit>> changes, Set<String> seen,
                                              String newName) {
        HLSPCompiler.Snapshot snapshot = target.snapshot;
        HLSPCompiler.Symbol decl = target.canon0;
        List<int[]> offsets = new ArrayList<>();
        List<String> sources = new ArrayList<>();
        if ("field".equals(decl.kind) && decl.parentId != null) {
            HLSPCompiler.Symbol owner = byId(snapshot, decl.parentId);
            if (owner == null || !isPrimaryCtorParam(snapshot, owner, decl)) {
                return;
            }
            // The front end does not resolve calls that use named arguments yet, so constructor
            // calls are found by name in every file that mentions the type.
            Set<String> files = new LinkedHashSet<>();
            Set<String> declStarts = new LinkedHashSet<>();
            files.add(owner.sourceName);
            for (HLSPCompiler.Symbol s : groupOf(snapshot, new Symbol(owner.id, owner.kind,
                    owner.parentId, owner.sourceName))) {
                for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, true)) {
                    files.add(occ.sourceName);
                    if (occ.declaration) {
                        declStarts.add(occ.sourceName + ":" + occ.start);
                    }
                }
            }
            Pattern call = Pattern.compile("(?<![\\w$])" + Pattern.quote(owner.name) + "\\s*\\(");
            for (String file : files) {
                String text = snapshot.sourceText(file);
                if (text == null) {
                    continue;
                }
                Matcher m = call.matcher(mask(text));
                while (m.find()) {
                    if (!declStarts.contains(file + ":" + m.start())) {
                        sources.add(file);
                        offsets.add(new int[]{m.start() + owner.name.length()});
                    }
                }
            }
        } else if ("parameter".equals(decl.kind) && decl.parentId != null) {
            HLSPCompiler.Symbol method = byId(snapshot, decl.parentId);
            if (method == null || !isCallable(method)) {
                return;
            }
            Set<String> files = new LinkedHashSet<>();
            Set<String> declStarts = new LinkedHashSet<>();
            files.add(method.sourceName);
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (isCallable(s) && s.name.equals(method.name)
                        && canonical(snapshot, s).id.equals(method.id)) {
                    for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, true)) {
                        files.add(occ.sourceName);
                        if (occ.declaration) {
                            declStarts.add(occ.sourceName + ":" + occ.start);
                        }
                    }
                }
            }
            Pattern call = Pattern.compile("(?<![\\w$])" + Pattern.quote(method.name) + "\\s*\\(");
            for (String file : files) {
                String text = snapshot.sourceText(file);
                if (text == null) {
                    continue;
                }
                Matcher m = call.matcher(mask(text));
                while (m.find()) {
                    int end = m.start() + method.name.length();
                    if (!declStarts.contains(file + ":" + m.start()) && callArity(text, end) == method.arity) {
                        sources.add(file);
                        offsets.add(new int[]{end});
                    }
                }
            }
        } else {
            return;
        }
        for (int k = 0; k < offsets.size(); k++) {
            String source = sources.get(k);
            String text = snapshot.sourceText(source);
            for (int[] range : namedArguments(text, offsets.get(k)[0], target.oldName)) {
                if (!seen.add(source + ":" + range[0])) {
                    continue;
                }
                TextDocument occDoc = HadraFormatSupport.documentFor(document, snapshot, source);
                if (occDoc != null) {
                    changes.computeIfAbsent(source, x -> new ArrayList<>())
                            .add(new TextEdit(occDoc.range(range[0], range[1]), newName));
                }
            }
        }
    }

    private static boolean isPrimaryCtorParam(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol owner,
                                              HLSPCompiler.Symbol field) {
        if (owner.sourceName == null || !owner.sourceName.equals(field.sourceName)) {
            return false;
        }
        String masked = mask(snapshot.sourceText(owner.sourceName));
        int depth = 0;
        for (int i = owner.selectionEnd; i < field.selectionStart && i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c == '{') {
                return false;
            }
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
        }
        return depth > 0;
    }

    /** [start,end) of every {@code name =} at an argument start of the call whose name ends at {@code from}. */
    static List<int[]> namedArguments(String text, int from, String name) {
        List<int[]> out = new ArrayList<>();
        String m = mask(text);
        int i = from;
        while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
            i++;
        }
        if (i >= m.length() || m.charAt(i) != '(') {
            return out;
        }
        int depth = 0;
        boolean argStart = false;
        for (; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
                argStart = depth == 1;
                continue;
            }
            if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    break;
                }
                continue;
            }
            if (depth == 1 && c == ',') {
                argStart = true;
                continue;
            }
            if (depth == 1 && argStart && !Character.isWhitespace(c)) {
                argStart = false;
                if (Character.isJavaIdentifierStart(c)) {
                    int e = i;
                    while (e < m.length() && Character.isJavaIdentifierPart(m.charAt(e))) {
                        e++;
                    }
                    int k = e;
                    while (k < m.length() && Character.isWhitespace(m.charAt(k))) {
                        k++;
                    }
                    if (k < m.length() && m.charAt(k) == '=' && (k + 1 >= m.length() || m.charAt(k + 1) != '=')
                            && m.substring(i, e).equals(name)) {
                        out.add(new int[]{i, e});
                    }
                    i = e - 1;
                }
            }
        }
        return out;
    }

    static HLSPCompiler.Symbol byId(HLSPCompiler.Snapshot snapshot, String id) {
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ symbols

    private record Symbol(String id, String kind, String parentId, String sourceName) {
    }

    static final class Target {
        HLSPCompiler.Snapshot snapshot;
        HLSPCompiler.Symbol canon0;
        Symbol canon;
        String oldName;
        Range range;
    }

    private static void requireRenamableDocument(TextDocument document) {
        String uri = document == null ? null : document.uri();
        if (uri == null || HadraProjectState.pathOfUri(uri) == null) {
            throw new RenameException(E_OUTSIDE, "only files of the local project can be renamed");
        }
        String name = uri.substring(uri.lastIndexOf('/') + 1);
        if (name.equalsIgnoreCase("module.hl")) {
            throw new RenameException(E_OUTSIDE, "module descriptors cannot be refactored");
        }
        Path p = Path.of(HadraProjectState.pathOfUri(uri));
        for (Path part : p) {
            String s = part.toString();
            if (s.equals("target") || s.equals(".git") || s.equals("build") || s.equals("out")) {
                throw new RenameException(E_OUTSIDE, "generated or build output is not part of the project");
            }
        }
    }

    static Target resolve(TextDocument document, int offset) {
        HadraProjectState state = HadraProjects.stateFor(document);
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(document, state);
        HLSPCompiler.Occurrence occ = snapshot.occurrenceAt(document.uri(), offset);
        if (occ == null || occ.declarationId == null) {
            return null;
        }
        HLSPCompiler.Symbol sym = null;
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.id.equals(occ.declarationId)) {
                sym = s;
                break;
            }
        }
        if (sym == null) {
            return null;
        }
        HLSPCompiler.Symbol canon = canonical(snapshot, sym);
        if (canon.sourceName != null && !occ.declaration && isCallable(canon)) {
            canon = overloadAt(snapshot, canon, snapshot.sourceText(occ.sourceName), occ);
            if ("method".equals(canon.kind) && canon.parentId != null) {
                canon = new Hierarchy(snapshot).targetOf(occ, canon);
            }
        }
        if (canon.sourceName == null) {
            throw new RenameException(E_LIBRARY, "'" + sym.name + "' is declared outside the project");
        }
        String old = document.text().substring(Math.min(occ.start, document.length()),
                Math.min(occ.end, document.length()));
        Target t = new Target();
        t.snapshot = snapshot;
        t.canon0 = canon;
        t.canon = new Symbol(canon.id, canon.kind, canon.parentId, canon.sourceName);
        t.oldName = canon.name;
        if (!old.equals(canon.name)) {
            throw new RenameException(E_LIBRARY, "'" + old + "' is not a renamable name here");
        }
        t.range = document.range(occ.start, occ.end);
        return t;
    }

    /** Project declaration a (possibly external) symbol stands for, or the symbol itself. */
    static HLSPCompiler.Symbol canonical(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol s) {
        if (s.sourceName != null) {
            if ("constructor".equals(s.kind) && s.parentId != null) {
                for (HLSPCompiler.Symbol t : snapshot.symbols()) {
                    if (t.id.equals(s.parentId)) {
                        return t;
                    }
                }
            }
            return s;
        }
        if (s.ownerType == null) {
            return s;
        }
        for (HLSPCompiler.Symbol d : snapshot.symbols()) {
            if (d.sourceName == null || !s.ownerType.equals(d.ownerType)) {
                continue;
            }
            switch (s.kind) {
                case "constructor":
                    if (TYPE_KINDS.contains(d.kind) && d.parentId == null) {
                        return d;
                    }
                    break;
                case "field":
                case "enumMember":
                    if (d.kind.equals(s.kind) && d.name.equals(s.name)) {
                        return d;
                    }
                    break;
                case "method":
                    // external instance methods count the receiver as first parameter
                    if (d.kind.equals("method") && d.name.equals(s.name) && d.arity == s.arity - 1) {
                        return d;
                    }
                    break;
                default:
                    if (TYPE_KINDS.contains(s.kind) && TYPE_KINDS.contains(d.kind)
                            && d.name.equals(s.name)) {
                        return d;
                    }
            }
        }
        if ("function".equals(s.kind)) {
            for (HLSPCompiler.Symbol d : snapshot.symbols()) {
                if (d.sourceName != null && d.parentId == null && "function".equals(d.kind)
                        && d.name.equals(s.name) && d.arity == s.arity) {
                    return d;
                }
            }
        }
        return s;
    }

    // The compiler resolves overloaded call sites by name (and a receiver-inflated arity), so a
    // call is attributed to an overload by counting its arguments in the source instead.

    static boolean isCallable(HLSPCompiler.Symbol s) {
        return "method".equals(s.kind) || "function".equals(s.kind);
    }

    /**
     * Type hierarchy of the project, read from the {@code : SuperList} of each declaration, so a
     * method is renamed together with the methods it overrides or implements.
     */
    static final class Hierarchy {
        final HLSPCompiler.Snapshot snapshot;
        final Map<String, HLSPCompiler.Symbol> types = new LinkedHashMap<>();
        final Map<String, List<HLSPCompiler.Symbol>> supers = new LinkedHashMap<>();
        final Map<String, List<HLSPCompiler.Symbol>> libSupers = new LinkedHashMap<>();

        Hierarchy(HLSPCompiler.Snapshot snapshot) {
            this.snapshot = snapshot;
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (s.sourceName != null && TYPE_KINDS.contains(s.kind)) {
                    types.put(s.id, s);
                }
            }
            for (HLSPCompiler.Symbol t : types.values()) {
                List<HLSPCompiler.Symbol> sup = new ArrayList<>();
                List<HLSPCompiler.Symbol> lib = new ArrayList<>();
                for (String name : superNames(t)) {
                    HLSPCompiler.Symbol found = null;
                    for (HLSPCompiler.Symbol c : types.values()) {
                        if (c.name.equals(name) && !c.id.equals(t.id)) {
                            found = c;
                            break;
                        }
                    }
                    if (found != null) {
                        sup.add(found);
                        continue;
                    }
                    for (HLSPCompiler.Symbol c : snapshot.symbols()) {
                        if (c.sourceName == null && TYPE_KINDS.contains(c.kind) && c.name.equals(name)
                                && c.ownerType != null) {
                            lib.add(c);
                            break;
                        }
                    }
                }
                supers.put(t.id, sup);
                libSupers.put(t.id, lib);
            }
        }

        /** Simple names after the ':' of the declaration header. */
        List<String> superNames(HLSPCompiler.Symbol t) {
            List<String> out = new ArrayList<>();
            String text = snapshot.sourceText(t.sourceName);
            if (text == null) {
                return out;
            }
            String m = mask(text);
            int depth = 0;
            int i = Math.min(t.selectionEnd, m.length());
            for (; i < m.length(); i++) {
                char c = m.charAt(i);
                if (c == '{' || c == ';' || c == '=' && depth == 0) {
                    return out;
                }
                if (c == '(' || c == '<') {
                    depth++;
                } else if (c == ')' || c == '>') {
                    depth--;
                } else if (c == ':' && depth == 0) {
                    break;
                }
            }
            depth = 0;
            StringBuilder cur = new StringBuilder();
            for (i++; i < m.length(); i++) {
                char c = m.charAt(i);
                if (c == '{' || c == ';') {
                    break;
                }
                if (c == '<' || c == '(') {
                    depth++;
                } else if (c == '>' || c == ')') {
                    depth--;
                } else if (depth == 0 && c == ',') {
                    addName(out, cur);
                    cur.setLength(0);
                } else if (depth == 0) {
                    cur.append(c);
                }
            }
            addName(out, cur);
            return out;
        }

        private static void addName(List<String> out, StringBuilder raw) {
            String n = raw.toString().trim();
            int dot = n.lastIndexOf('.');
            if (dot >= 0) {
                n = n.substring(dot + 1);
            }
            if (!n.isEmpty() && Character.isJavaIdentifierStart(n.charAt(0))) {
                out.add(n.split("\\s+")[0]);
            }
        }

        /**
         * Does this call belong to the renamed method? The compiler attributes calls by name, so
         * the receiver's static type is read from the source and looked up through its ancestors.
         */
        boolean isUseOfMembers(HLSPCompiler.Occurrence occ, HLSPCompiler.Symbol attributed,
                               Set<String> memberIds, HLSPCompiler.Symbol canon) {
            String text = snapshot.sourceText(occ.sourceName);
            int n = callArity(text, occ.end);
            if (n >= 0 && n != canon.arity) {
                return false;
            }
            if (n < 0) {
                return isOverloadUse(snapshot, this, memberIds, canon, occ);
            }
            HLSPCompiler.Symbol[] r = receiverOf(occ);
            boolean known = r != null;
            HLSPCompiler.Symbol receiver = known ? r[0] : null;
            if (known) {
                if (receiver == null) {
                    return false; // library receiver: not ours
                }
                List<String> chain = new ArrayList<>();
                chain.add(receiver.id);
                chain.addAll(ancestors(receiver.id));
                for (String t : chain) {
                    List<HLSPCompiler.Symbol> d = declared(Set.of(t), canon.name, canon.arity);
                    if (!d.isEmpty()) {
                        return memberIds.contains(d.get(0).id);
                    }
                }
            }
            HLSPCompiler.Symbol c = canonical(snapshot, attributed);
            return memberIds.contains(c.id);
        }

        /** Static receiver type of the call at {@code occ}: null if unknown, {null} if a library type. */
        HLSPCompiler.Symbol[] receiverOf(HLSPCompiler.Occurrence occ) {
            String text = snapshot.sourceText(occ.sourceName);
            String m = mask(text);
            int i = occ.start - 1;
            while (i >= 0 && Character.isWhitespace(m.charAt(i))) {
                i--;
            }
            if (i >= 0 && m.charAt(i) == '.') {
                return exprType(occ.sourceName, text, m, i, occ);
            }
            HLSPCompiler.Symbol t = enclosingType(occ);
            return t == null ? null : new HLSPCompiler.Symbol[]{t};
        }

        /**
         * Static type of the expression that ends right before index {@code end} (exclusive):
         * null if unknown, {null} for a library type, {type} for a project type. Follows simple
         * names, {@code this}, field accesses, calls and constructor calls.
         */
        HLSPCompiler.Symbol[] exprType(String source, String text, String m, int end,
                                       HLSPCompiler.Occurrence at) {
            int i = end - 1;
            while (i >= 0 && Character.isWhitespace(m.charAt(i))) {
                i--;
            }
            if (i < 0) {
                return null;
            }
            if (m.charAt(i) == ')') {
                int depth = 0;
                int open = -1;
                for (int k = i; k >= 0; k--) {
                    char c = m.charAt(k);
                    if (c == ')') {
                        depth++;
                    } else if (c == '(' && --depth == 0) {
                        open = k;
                        break;
                    }
                }
                if (open < 0) {
                    return null;
                }
                int ne = open - 1;
                while (ne >= 0 && Character.isWhitespace(m.charAt(ne))) {
                    ne--;
                }
                int nameEnd = ne + 1;
                while (ne >= 0 && Character.isJavaIdentifierPart(m.charAt(ne))) {
                    ne--;
                }
                int nameStart = ne + 1;
                if (nameEnd == nameStart) {
                    return null; // parenthesised expression
                }
                String name = m.substring(nameStart, nameEnd);
                int before = nameStart - 1;
                while (before >= 0 && Character.isWhitespace(m.charAt(before))) {
                    before--;
                }
                HLSPCompiler.Symbol[] recv;
                if (before >= 0 && m.charAt(before) == '.') {
                    recv = exprType(source, text, m, before, at);
                } else {
                    HLSPCompiler.Symbol t = enclosingTypeAt(source, nameStart);
                    if (Character.isUpperCase(name.charAt(0))) {
                        HLSPCompiler.Symbol ctor = typeByName(name);
                        return new HLSPCompiler.Symbol[]{ctor}; // constructor call (null = library type)
                    }
                    recv = t == null ? null : new HLSPCompiler.Symbol[]{t};
                }
                if (recv == null) {
                    return null;
                }
                if (recv[0] == null) {
                    return new HLSPCompiler.Symbol[]{null};
                }
                int arity = callArity(text, nameEnd);
                List<String> chain = new ArrayList<>();
                chain.add(recv[0].id);
                chain.addAll(ancestors(recv[0].id));
                for (String t : chain) {
                    List<HLSPCompiler.Symbol> d = declared(Set.of(t), name, arity);
                    if (!d.isEmpty()) {
                        String rt = d.get(0).returnType;
                        if (rt == null || rt.isEmpty()) {
                            return null;
                        }
                        return new HLSPCompiler.Symbol[]{typeByName(rt)};
                    }
                }
                return null;
            }
            if (!Character.isJavaIdentifierPart(m.charAt(i))) {
                return null;
            }
            int idEnd = i + 1;
            while (i >= 0 && Character.isJavaIdentifierPart(m.charAt(i))) {
                i--;
            }
            int idStart = i + 1;
            String id = m.substring(idStart, idEnd);
            int before = idStart - 1;
            while (before >= 0 && Character.isWhitespace(m.charAt(before))) {
                before--;
            }
            if (before >= 0 && m.charAt(before) == '.') {
                HLSPCompiler.Symbol[] recv = exprType(source, text, m, before, at);
                if (recv == null) {
                    return null;
                }
                if (recv[0] == null) {
                    return new HLSPCompiler.Symbol[]{null};
                }
                List<String> chain = new ArrayList<>();
                chain.add(recv[0].id);
                chain.addAll(ancestors(recv[0].id));
                for (HLSPCompiler.Symbol f : snapshot.symbols()) {
                    if (f.sourceName != null && "field".equals(f.kind) && f.name.equals(id)
                            && chain.contains(f.parentId)) {
                        return f.returnType == null || f.returnType.isEmpty()
                                ? null : new HLSPCompiler.Symbol[]{typeByName(f.returnType)};
                    }
                }
                return null;
            }
            if (id.equals("this")) {
                HLSPCompiler.Symbol t = enclosingTypeAt(source, idStart);
                return t == null ? null : new HLSPCompiler.Symbol[]{t};
            }
            HLSPCompiler.Symbol sym = snapshot.symbolAt(source, idStart);
            if (sym == null) {
                return null;
            }
            String typeName = typeNameOf(sym, text);
            if (typeName != null) {
                return new HLSPCompiler.Symbol[]{typeByName(typeName)};
            }
            if (TYPE_KINDS.contains(sym.kind)) {
                HLSPCompiler.Symbol t = canonical(snapshot, sym);
                return new HLSPCompiler.Symbol[]{t.sourceName != null ? t : null};
            }
            return null;
        }

        /** The declared method a call really targets, from its receiver type; {@code canon} if unknown. */
        HLSPCompiler.Symbol targetOf(HLSPCompiler.Occurrence occ, HLSPCompiler.Symbol canon) {
            HLSPCompiler.Symbol[] r = receiverOf(occ);
            if (r == null || r[0] == null) {
                return canon;
            }
            List<String> chain = new ArrayList<>();
            chain.add(r[0].id);
            chain.addAll(ancestors(r[0].id));
            for (String t : chain) {
                List<HLSPCompiler.Symbol> d = declared(Set.of(t), canon.name, canon.arity);
                if (!d.isEmpty()) {
                    return d.get(0);
                }
            }
            return canon;
        }

        /**
         * The declared method a call of {@code arity} arguments targets: looked up through the
         * receiver's type and its ancestors, otherwise among the methods of the same name.
         */
        HLSPCompiler.Symbol methodFor(HLSPCompiler.Occurrence occ, HLSPCompiler.Symbol fallback, int arity) {
            HLSPCompiler.Symbol[] r = receiverOf(occ);
            if (r != null && r[0] != null) {
                List<String> chain = new ArrayList<>();
                chain.add(r[0].id);
                chain.addAll(ancestors(r[0].id));
                for (String t : chain) {
                    List<HLSPCompiler.Symbol> d = declared(Set.of(t), fallback.name, arity);
                    if (!d.isEmpty()) {
                        return d.get(0);
                    }
                }
            }
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (s.sourceName != null && isCallable(s) && s.name.equals(fallback.name)
                        && s.arity == arity && java.util.Objects.equals(s.parentId, fallback.parentId)) {
                    return s;
                }
            }
            return fallback;
        }

        HLSPCompiler.Symbol typeByName(String name) {
            String simple = name;
            int lt = simple.indexOf('<');
            if (lt >= 0) {
                simple = simple.substring(0, lt);
            }
            int dot = simple.lastIndexOf('.');
            if (dot >= 0) {
                simple = simple.substring(dot + 1);
            }
            simple = simple.replace("[]", "").replace("?", "").trim();
            for (HLSPCompiler.Symbol t : types.values()) {
                if (t.name.equals(simple)) {
                    return t;
                }
            }
            return null;
        }

        HLSPCompiler.Symbol enclosingType(HLSPCompiler.Occurrence occ) {
            return enclosingTypeAt(occ.sourceName, occ.start);
        }

        HLSPCompiler.Symbol enclosingTypeAt(String source, int offset) {
            HLSPCompiler.Symbol best = null;
            for (HLSPCompiler.Symbol t : types.values()) {
                if (t.sourceName.equals(source) && t.start <= offset && offset <= t.end
                        && (best == null || t.end - t.start < best.end - best.start)) {
                    best = t;
                }
            }
            return best;
        }

        /** Declared type of a variable/field/parameter, or null when it is not a value. */
        String typeNameOf(HLSPCompiler.Symbol sym, String useText) {
            if (!isValueKind(sym.kind) || TYPE_KINDS.contains(sym.kind)) {
                return null;
            }
            if (sym.returnType != null && !sym.returnType.isEmpty()) {
                return sym.returnType;
            }
            String text = snapshot.sourceText(sym.sourceName);
            if (text == null) {
                return null;
            }
            Matcher tm = Pattern.compile("([\\w$.]+)\\s*(?:<[^<>;(){}]*>)?\\s*(?:\\[\\])*\\??\\s*$")
                    .matcher(mask(text).substring(0, Math.min(sym.selectionStart, text.length())));
            return tm.find() ? tm.group(1) : null;
        }

        Set<String> ancestors(String typeId) {
            Set<String> out = new LinkedHashSet<>();
            java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>(List.of(typeId));
            while (!todo.isEmpty()) {
                for (HLSPCompiler.Symbol s : supers.getOrDefault(todo.pop(), List.of())) {
                    if (out.add(s.id)) {
                        todo.push(s.id);
                    }
                }
            }
            return out;
        }

        Set<String> descendants(Set<String> roots) {
            Set<String> out = new LinkedHashSet<>(roots);
            boolean changed = true;
            while (changed) {
                changed = false;
                for (HLSPCompiler.Symbol t : types.values()) {
                    if (!out.contains(t.id)) {
                        for (HLSPCompiler.Symbol s : supers.get(t.id)) {
                            if (out.contains(s.id)) {
                                out.add(t.id);
                                changed = true;
                                break;
                            }
                        }
                    }
                }
            }
            return out;
        }

        List<HLSPCompiler.Symbol> declared(Set<String> typeIds, String name, int arity) {
            List<HLSPCompiler.Symbol> out = new ArrayList<>();
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (s.sourceName != null && isCallable(s) && s.name.equals(name) && s.arity == arity
                        && typeIds.contains(s.parentId)) {
                    out.add(s);
                }
            }
            return out;
        }

        /** Declared methods that override or are overridden by {@code m}, plus {@code m}. */
        Set<String> overrideMembers(HLSPCompiler.Symbol m) {
            Set<String> ids = new LinkedHashSet<>();
            ids.add(m.id);
            if (m.parentId == null || !types.containsKey(m.parentId) || !"method".equals(m.kind)) {
                return ids;
            }
            Set<String> chain = new LinkedHashSet<>(ancestors(m.parentId));
            chain.add(m.parentId);
            Set<String> roots = new LinkedHashSet<>();
            for (HLSPCompiler.Symbol d : declared(chain, m.name, m.arity)) {
                roots.add(d.parentId);
            }
            if (roots.isEmpty()) {
                roots.add(m.parentId);
            }
            for (HLSPCompiler.Symbol d : declared(descendants(roots), m.name, m.arity)) {
                ids.add(d.id);
            }
            return ids;
        }

        /** Every callable symbol of that name owned by a type of the members (any arity), declared or external. */
        List<HLSPCompiler.Symbol> pool(HLSPCompiler.Symbol m, Set<String> memberIds) {
            Set<String> owners = new LinkedHashSet<>();
            for (String id : memberIds) {
                HLSPCompiler.Symbol d = byId(snapshot, id);
                owners.add(d.parentId);
            }
            List<HLSPCompiler.Symbol> out = new ArrayList<>();
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (isCallable(s) && s.name.equals(m.name)) {
                    HLSPCompiler.Symbol c = canonical(snapshot, s);
                    if (c.sourceName != null && owners.contains(c.parentId)) {
                        out.add(s);
                    }
                }
            }
            return out;
        }

        /** Renaming a method that overrides a JDK method would silently break the override. */
        void requireNoLibraryOverride(HLSPCompiler.Symbol m, Set<String> memberIds) {
            for (String id : memberIds) {
                HLSPCompiler.Symbol d = byId(snapshot, id);
                if (d.parentId == null) {
                    continue; // top-level function: nothing to override
                }
                Set<String> chain = new LinkedHashSet<>(ancestors(d.parentId));
                chain.add(d.parentId);
                for (String t : chain) {
                    for (HLSPCompiler.Symbol lib : libSupers.getOrDefault(t, List.of())) {
                        try {
                            Class<?> c = Class.forName(lib.ownerType, false,
                                    HadraRename.class.getClassLoader());
                            for (java.lang.reflect.Method jm : c.getMethods()) {
                                if (jm.getName().equals(m.name) && jm.getParameterCount() == m.arity) {
                                    throw new RenameException(E_LIBRARY, "'" + m.name + "' overrides or implements "
                                            + lib.ownerType + "." + m.name + ", which is outside the project");
                                }
                            }
                        } catch (ClassNotFoundException | LinkageError unknown) {
                            // library not loadable here: cannot tell
                        }
                    }
                }
            }
        }
    }

    private static HLSPCompiler.Symbol overloadAt(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol canon,
                                                  String text, HLSPCompiler.Occurrence occ) {
        int n = callArity(text, occ.end);
        if (n < 0) {
            return canon;
        }
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.sourceName != null && isCallable(s) && s.name.equals(canon.name)
                    && java.util.Objects.equals(s.parentId, canon.parentId) && s.arity == n) {
                return s;
            }
        }
        return canon;
    }

    private static boolean isOverloadUse(HLSPCompiler.Snapshot snapshot, Hierarchy h, Set<String> memberIds,
                                         HLSPCompiler.Symbol canon, HLSPCompiler.Occurrence occ) {
        int n = callArity(snapshot.sourceText(occ.sourceName), occ.end);
        if (n < 0) {
            // not a call (method reference...): only unambiguous when there is a single overload
            Set<String> owners = new LinkedHashSet<>();
            for (String id : memberIds) {
                owners.add(byId(snapshot, id).parentId);
            }
            long overloads = snapshot.symbols().stream()
                    .filter(s -> s.sourceName != null && isCallable(s) && s.name.equals(canon.name)
                            && owners.contains(s.parentId)).count();
            return overloads <= memberIds.size();
        }
        return n == canon.arity;
    }

    /** Number of top-level arguments of the call whose name ends at {@code from}; -1 if not a call. */
    static int callArity(String text, int from) {
        String masked = mask(text);
        int i = from;
        while (i < masked.length() && Character.isWhitespace(masked.charAt(i))) {
            i++;
        }
        if (i >= masked.length() || masked.charAt(i) != '(') {
            return -1;
        }
        int depth = 0;
        int args = 0;
        boolean any = false;
        for (; i < masked.length(); i++) {
            char c = masked.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
                if (depth > 1) {
                    any = true;
                }
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    return any ? args + 1 : 0;
                }
            } else if (c == ',' && depth == 1) {
                args++;
                any = true;
            } else if (depth == 1 && !Character.isWhitespace(c)) {
                any = true;
            }
        }
        return -1;
    }

    private static List<HLSPCompiler.Symbol> groupOf(HLSPCompiler.Snapshot snapshot, Symbol canon) {
        List<HLSPCompiler.Symbol> group = new ArrayList<>();
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (canonical(snapshot, s).id.equals(canon.id)) {
                group.add(s);
            }
        }
        return group;
    }

    // ------------------------------------------------------------------ clash checks

    private static void checkClash(HLSPCompiler.Snapshot snapshot, Symbol canon,
                                   List<HLSPCompiler.Symbol> group, String newName) {
        HLSPCompiler.Symbol decl = null;
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.id.equals(canon.id)) {
                decl = s;
            }
        }
        Set<String> groupIds = new LinkedHashSet<>();
        for (HLSPCompiler.Symbol s : group) {
            groupIds.add(s.id);
        }
        for (HLSPCompiler.Symbol o : snapshot.symbols()) {
            if (groupIds.contains(o.id) || !o.name.equals(newName)) {
                continue;
            }
            String why = null;
            if (TYPE_KINDS.contains(decl.kind)) {
                if (TYPE_KINDS.contains(o.kind) && o.sourceName != null && sameScope(decl, o, true)) {
                    why = "type";
                } else if (TYPE_KINDS.contains(o.kind) && o.sourceName == null
                        && usedInFilesOf(snapshot, o, groupIds)) {
                    why = "imported type";
                }
            } else if ("method".equals(decl.kind) || "function".equals(decl.kind)) {
                if (o.sourceName != null && o.kind.equals(decl.kind) && o.arity == decl.arity
                        && groupParents(snapshot, groupIds).contains(o.parentId)) {
                    why = decl.kind;
                }
            } else if ("field".equals(decl.kind) || "enumMember".equals(decl.kind)) {
                if (o.sourceName != null && ("field".equals(o.kind) || "enumMember".equals(o.kind))
                        && java.util.Objects.equals(o.parentId, decl.parentId)) {
                    why = "field";
                }
            } else if ("typeParameter".equals(decl.kind)) {
                if ("typeParameter".equals(o.kind) && java.util.Objects.equals(o.parentId, decl.parentId)) {
                    why = "type parameter";
                }
            } else if ("variable".equals(decl.kind) || "parameter".equals(decl.kind)) {
                if (isValueKind(o.kind) && capturesInScope(snapshot, decl, o)) {
                    why = o.kind;
                }
            }
            if (why != null) {
                throw new RenameException(E_CLASH,
                        "cannot rename '" + decl.name + "' to '" + newName + "': a " + why
                                + " named '" + newName + "' already exists in this scope");
            }
        }
    }

    private static Set<String> groupParents(HLSPCompiler.Snapshot snapshot, Set<String> ids) {
        Set<String> out = new LinkedHashSet<>();
        for (String id : ids) {
            HLSPCompiler.Symbol d = byId(snapshot, id);
            if (d != null && d.sourceName != null) {
                out.add(d.parentId);
            }
        }
        return out;
    }

    private static boolean isValueKind(String kind) {
        return TYPE_KINDS.contains(kind) || "variable".equals(kind) || "parameter".equals(kind) || "field".equals(kind)
                || "enumMember".equals(kind);
    }

    private static boolean sameScope(HLSPCompiler.Symbol a, HLSPCompiler.Symbol b, boolean sameFqnPackage) {
        if (!java.util.Objects.equals(a.parentId, b.parentId)) {
            return false;
        }
        String oa = a.ownerType;
        String ob = b.ownerType;
        if (oa == null || ob == null) {
            return true;
        }
        int ia = oa.lastIndexOf('.');
        int ib = ob.lastIndexOf('.');
        return (ia < 0 ? "" : oa.substring(0, ia)).equals(ib < 0 ? "" : ob.substring(0, ib));
    }

    private static boolean usedInFilesOf(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol other,
                                         Set<String> groupIds) {
        Set<String> files = new LinkedHashSet<>();
        for (String id : groupIds) {
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(id, true)) {
                files.add(occ.sourceName);
            }
        }
        for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(other.id, true)) {
            if (files.contains(occ.sourceName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Would a local/parameter renamed to {@code o}'s name collide with, shadow or capture {@code o}?
     * Scopes are approximated by the span between a declaration and its last use, which keeps
     * sequential blocks that reuse a name from being flagged.
     */
    private static boolean capturesInScope(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol decl,
                                           HLSPCompiler.Symbol o) {
        boolean oLocal = o.sourceName != null && ("variable".equals(o.kind) || "parameter".equals(o.kind));
        if (oLocal && java.util.Objects.equals(o.parentId, decl.parentId)
                && ("parameter".equals(o.kind) || "parameter".equals(decl.kind))) {
            return true; // a parameter is in scope for the whole method body
        }
        int[] declSpan = span(snapshot, decl);
        declSpan[1] = Math.max(declSpan[1], scopeEnd(snapshot, decl));
        int[] oSpan = o.sourceName == null || o.sourceName.equals(decl.sourceName) ? span(snapshot, o) : null;
        if (oSpan != null && oLocal) {
            oSpan[1] = Math.max(oSpan[1], scopeEnd(snapshot, o));
        }
        if (oLocal && oSpan != null) {
            // renamed uses fall inside o's scope: they would be captured by o
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(decl.id, true)) {
                if (occ.sourceName.equals(decl.sourceName) && occ.start >= oSpan[0] && occ.end <= oSpan[1]) {
                    return true;
                }
            }
        }
        boolean declaredBefore = !oLocal || o.selectionStart < decl.selectionStart;
        if (declaredBefore) {
            // o (outer local, field, type...) is used where the renamed symbol now shadows it
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(o.id, true)) {
                if (decl.sourceName.equals(occ.sourceName) && occ.start >= declSpan[0] && occ.end <= declSpan[1]) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * End offset of the block a local/parameter is visible in: the closing brace of the innermost
     * enclosing block, or of the statement body when declared in a {@code for (...)} / method header.
     */
    static int scopeEnd(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol s) {
        String text = s.sourceName == null ? null : snapshot.sourceText(s.sourceName);
        if (text == null) {
            return -1;
        }
        String m = mask(text);
        int open = -1;
        int depth = 0;
        for (int i = Math.min(s.selectionStart, m.length()) - 1; i >= 0; i--) {
            char c = m.charAt(i);
            if (c == ')' || c == '}' || c == ']') {
                depth++;
            } else if (c == '(' || c == '{' || c == '[') {
                if (depth == 0) {
                    open = i;
                    break;
                }
                depth--;
            }
        }
        if (open < 0) {
            return m.length();
        }
        int close = matching(m, open);
        if (m.charAt(open) != '(' || close < 0) {
            return close < 0 ? m.length() : close + 1;
        }
        // header of for/catch/method: the scope is the body that follows
        int i = close + 1;
        while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
            i++;
        }
        if (m.startsWith("->", i)) {
            i += 2;
            while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
                i++;
            }
        }
        if (i < m.length() && m.charAt(i) == '{') {
            int end = matching(m, i);
            return end < 0 ? m.length() : end + 1;
        }
        int semi = m.indexOf(';', i);
        return semi < 0 ? m.length() : semi + 1;
    }

    private static int matching(String m, int open) {
        int depth = 0;
        for (int i = open; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '(' || c == '{' || c == '[') {
                depth++;
            } else if (c == ')' || c == '}' || c == ']') {
                if (--depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** [declaration start, end of last use] of a symbol within its own source. */
    private static int[] span(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol s) {
        int lo = s.sourceName == null ? Integer.MAX_VALUE : s.selectionStart;
        int hi = s.sourceName == null ? -1 : s.selectionEnd;
        for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, true)) {
            if (s.sourceName == null || s.sourceName.equals(occ.sourceName)) {
                lo = Math.min(lo, occ.start);
                hi = Math.max(hi, occ.end);
            }
        }
        return new int[]{lo, hi};
    }

    private static void requireFree(String newUri) {
        String path = HadraProjectState.pathOfUri(newUri);
        if (path != null && Files.exists(Path.of(path))) {
            throw new RenameException(E_CLASH, "file " + path + " already exists");
        }
    }

    // ------------------------------------------------------------------ packages

    private static final class PackageRef {
        String qualified;     // the whole qualified name on the line
        int segIndex;         // renamed segment
        String segment;
        int segStart;
        int segEnd;
        List<String> packageSegments; // leading segments that are package segments
    }

    private static PackageRef packageAt(String text, int offset) {
        String masked = mask(text);
        for (Pattern p : new Pattern[]{PACKAGE_LINE, IMPORT_LINE}) {
            Matcher m = p.matcher(masked);
            while (m.find()) {
                int start = m.start(1);
                int end = m.end(1);
                if (offset < start || offset > end) {
                    continue;
                }
                String name = masked.substring(start, end);
                String[] segs = name.split("\\.");
                int pos = start;
                int packageCount = 0;
                for (String seg : segs) {
                    if (p == PACKAGE_LINE || (!seg.isEmpty() && !Character.isUpperCase(seg.charAt(0)))) {
                        packageCount++;
                    } else {
                        break;
                    }
                }
                for (int i = 0; i < segs.length; i++) {
                    int segEnd = pos + segs[i].length();
                    if (offset >= pos && offset <= segEnd && i < packageCount && !segs[i].isEmpty()) {
                        PackageRef ref = new PackageRef();
                        ref.qualified = name;
                        ref.segIndex = i;
                        ref.segment = segs[i];
                        ref.segStart = pos;
                        ref.segEnd = segEnd;
                        ref.packageSegments = List.of(segs).subList(0, i + 1);
                        return ref;
                    }
                    pos = segEnd + 1;
                }
            }
        }
        return null;
    }

    private static WorkspaceEdit renamePackage(TextDocument document, PackageRef ref, String newName) {
        if (newName.equals(ref.segment)) {
            return null;
        }
        HadraProjectState state = HadraProjects.stateFor(document);
        String oldQ = String.join(".", ref.packageSegments);
        String newQ = oldQ.substring(0, oldQ.length() - ref.segment.length()) + newName;
        Map<String, TextDocument> files = new LinkedHashMap<>();
        for (HadraProjectState.ProjectFile pf : state.projectFiles(document)) {
            files.put(pf.uri, pf.document);
        }
        files.put(document.uri(), document);

        Pattern use = Pattern.compile("(?<![\\w$.])" + Pattern.quote(oldQ) + "(?![\\w$])");
        Map<String, List<TextEdit>> changes = new LinkedHashMap<>();
        Map<String, String> fileRenames = new LinkedHashMap<>();
        boolean dotted = oldQ.indexOf('.') >= 0;
        for (TextDocument doc : files.values()) {
            String masked = mask(doc.text());
            List<TextEdit> edits = new ArrayList<>();
            Matcher m = use.matcher(masked);
            while (m.find()) {
                if (!dotted && !onPackageOrImportLine(masked, m.start())) {
                    continue; // a bare single segment elsewhere is just an identifier
                }
                int s = m.end() - ref.segment.length();
                edits.add(new TextEdit(doc.range(s, m.end()), newName));
            }
            if (!edits.isEmpty()) {
                changes.put(doc.uri(), edits);
            }
            Matcher pm = PACKAGE_LINE.matcher(masked);
            if (pm.find()) {
                String declared = pm.group(1);
                if (declared.equals(oldQ) || declared.startsWith(oldQ + ".")) {
                    String moved = movedUri(doc.uri(), declared, oldQ, newQ);
                    if (moved != null) {
                        requireFree(moved);
                        fileRenames.put(doc.uri(), moved);
                    }
                }
            }
        }
        for (String declaredUri : fileRenames.values()) {
            String path = HadraProjectState.pathOfUri(declaredUri);
            if (path != null && Files.exists(Path.of(path))) {
                throw new RenameException(E_CLASH, "file " + path + " already exists");
            }
        }
        return changes.isEmpty() ? null : new WorkspaceEdit(changes, fileRenames);
    }

    /** Where a file moves when the package {@code oldQ} becomes {@code newQ}; null if its directory does not mirror the package. */
    private static String movedUri(String uri, String declared, String oldQ, String newQ) {
        int slash = uri.lastIndexOf('/');
        String dir = uri.substring(0, slash);
        String declaredPath = declared.replace('.', '/');
        if (!dir.endsWith("/" + declaredPath)) {
            return null;
        }
        String base = dir.substring(0, dir.length() - declaredPath.length());
        String renamed = newQ + declared.substring(oldQ.length());
        return base + renamed.replace('.', '/') + uri.substring(slash);
    }

    private static boolean onPackageOrImportLine(String masked, int offset) {
        int ls = masked.lastIndexOf('\n', offset - 1) + 1;
        String before = masked.substring(ls, offset).trim();
        return before.equals("package") || before.equals("def package")
                || before.equals("import") || before.equals("def import");
    }

    /** Blanks comments, strings and chars (same offsets) so scans only see code. */
    static String mask(String text) {
        char[] c = text.toCharArray();
        int i = 0;
        while (i < c.length) {
            if (c[i] == '/' && i + 1 < c.length && c[i + 1] == '/') {
                while (i < c.length && c[i] != '\n') {
                    c[i++] = ' ';
                }
            } else if (c[i] == '/' && i + 1 < c.length && c[i + 1] == '*') {
                c[i++] = ' ';
                c[i++] = ' ';
                while (i < c.length && !(c[i] == '*' && i + 1 < c.length && c[i + 1] == '/')) {
                    if (c[i] != '\n') {
                        c[i] = ' ';
                    }
                    i++;
                }
                for (int k = 0; k < 2 && i < c.length; k++) {
                    c[i++] = ' ';
                }
            } else if (c[i] == '"' || c[i] == '\'') {
                char q = c[i];
                c[i++] = ' ';
                while (i < c.length && c[i] != q && c[i] != '\n') {
                    if (c[i] == '\\' && i + 1 < c.length) {
                        c[i++] = ' ';
                    }
                    c[i++] = ' ';
                }
                if (i < c.length && c[i] == q) {
                    c[i++] = ' ';
                }
            } else {
                i++;
            }
        }
        return new String(c);
    }
}
