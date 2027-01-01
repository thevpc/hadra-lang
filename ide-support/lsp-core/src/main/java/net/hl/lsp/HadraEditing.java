package net.hl.lsp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.hl.compiler.lsp.HLSPCompiler;
import net.hl.lsp.api.CodeActionItem;
import net.hl.lsp.api.InlayHintInfo;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.SignatureHelpResult;
import net.hl.lsp.api.TextDocument;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;
import net.hl.lsp.api.WorkspaceSymbolInfo;

/** Workspace symbols, signature help and code actions on top of the compiler snapshot. */
final class HadraEditing {

    private static final Set<String> TYPE_KINDS = Set.of("class", "interface", "enum", "struct", "type");
    private static final Set<String> SYMBOL_KINDS = Set.of("class", "interface", "enum", "struct", "type",
            "method", "function", "field", "enumMember");
    private static final Set<String> NOT_CALLS = Set.of("if", "for", "while", "switch", "catch", "synchronized",
            "return", "new", "when", "match", "assert", "throw", "try", "elif");
    private static final String[] JDK_PACKAGES = {"java.util", "java.io", "java.time", "java.nio.file",
            "java.util.function", "java.util.concurrent", "java.math", "java.net", "java.util.stream"};
    private static final Pattern HL_ERROR =
            Pattern.compile("(HL-E-[A-Z0-9-]+): line (\\d+): (.*)", Pattern.DOTALL);
    private static final Pattern IMPORT_STATEMENT = Pattern.compile(
            "^[ \\t]*import[ \\t]+([\\w$.*@()\\s]+?)(?:[ \\t]+as[ \\t]+([\\w$]+))?[ \\t]*;[ \\t]*(?:\\r?\\n)?",
            Pattern.MULTILINE);
    private static final Pattern PACKAGE_STATEMENT =
            Pattern.compile("^[ \\t]*(?:def[ \\t]+)?package[ \\t]+([\\w$.]+)[ \\t]*;[ \\t]*(?:\\r?\\n)?", Pattern.MULTILINE);

    private HadraEditing() {
    }

    // ------------------------------------------------------------------ diagnostics

    /**
     * Dialect errors come out of the front end as exceptions "HL-E-X: line N: message" without a
     * position. Gives them their code and the range of the offending token on that line, and drops
     * them when the line of this document does not contain the token (the error is from another file).
     */
    static Diagnostic refine(TextDocument document, Diagnostic d) {
        Matcher m = HL_ERROR.matcher(d.message());
        if (!m.find()) {
            return d;
        }
        String code = m.group(1);
        int line = Integer.parseInt(m.group(2)) - 1;
        String message = code + ": " + m.group(3);
        if (line < 0 || line >= document.lineCount()) {
            return null;
        }
        int ls = document.lineStartOffset(line);
        String lineText = document.lineText(line);
        int[] span = null;
        Matcher tok = Pattern.compile("`([^`]+)`").matcher(m.group(3));
        String token = tok.find() ? tok.group(1) : null;
        if ("HL-E-OLD-SYNTAX".equals(code)) {
            int[] oldSpan = oldSyntaxSpan(lineText);
            span = oldSpan != null ? oldSpan : new int[]{0, Math.max(1, lineText.stripTrailing().length())};
        } else if ("HL-E-ARRAY-DECLARATOR".equals(code)) {
            Matcher a = ARRAY_DECLARATOR.matcher(lineText);
            if (a.find()) {
                span = new int[]{a.start(), a.end()};
            } else {
                return null;
            }
        } else if (token != null && token.matches("[\\w$.]+")) {
            Matcher w = Pattern.compile("(?<![\\w$.])" + Pattern.quote(token) + "(?![\\w$])").matcher(lineText);
            if (w.find()) {
                span = new int[]{w.start(), w.end()};
            } else {
                return null;
            }
        } else {
            int first = 0;
            while (first < lineText.length() && Character.isWhitespace(lineText.charAt(first))) {
                first++;
            }
            span = new int[]{first, Math.max(first + 1, lineText.stripTrailing().length())};
        }
        return new Diagnostic(document.range(ls + span[0], ls + span[1]), d.severity(), code, d.source(), message);
    }

    private static final Pattern ARRAY_DECLARATOR =
            Pattern.compile("\\b([A-Z][\\w.<>]*)\\s+([A-Za-z_$][\\w$]*)\\s*\\[([^\\]]*)\\]");
    private static final Pattern OLD_TYPE_SYNTAX =
            Pattern.compile("\\btype\\s+(?:class|interface|enum|alias)\\b");
    private static final Pattern OLD_USE_SYNTAX =
            Pattern.compile("@use\\s+syntax\\b");
    private static final Pattern OLD_IMPORT_PACKAGE =
            Pattern.compile("\\bimport\\s+package\\b");
    private static final Pattern OLD_PACKAGE =
            Pattern.compile("(?<![\\w$.])package\\b");

    /** The old Standard Dialect spelling on a line: the range to rewrite and its replacement. */
    private static int[] oldSyntaxSpan(String line) {
        Matcher m = OLD_USE_SYNTAX.matcher(line);
        if (m.find()) {
            return new int[]{m.start(), m.end()};
        }
        m = OLD_TYPE_SYNTAX.matcher(line);
        if (m.find()) {
            return new int[]{m.start(), m.end()};
        }
        m = OLD_IMPORT_PACKAGE.matcher(line);
        if (m.find()) {
            return new int[]{m.start(), m.end()};
        }
        m = OLD_PACKAGE.matcher(line);
        while (m.find()) {
            String before = line.substring(0, m.start()).stripTrailing();
            if (before.endsWith("def")) {
                continue;
            }
            return new int[]{m.start(), m.end()};
        }
        return null;
    }

    /** The Standard Dialect v1 spelling of an old diagnostic token, or null when it has no direct rewrite. */
    private static String oldSyntaxReplacement(String old) {
        String n = old == null ? "" : old.trim().replaceAll("\\s+", " ");
        if (n.equals("package")) {
            return "def package";
        }
        if (n.equals("@use syntax")) {
            return "def syntax";
        }
        if (n.equals("type class")) {
            return "type";
        }
        if (n.equals("type interface")) {
            return "@interface type";
        }
        if (n.equals("type enum")) {
            return "@enum type";
        }
        if (n.equals("type alias")) {
            return "type";
        }
        return null;
    }

    // ------------------------------------------------------------------ workspace symbols

    static List<WorkspaceSymbolInfo> workspaceSymbols(String query, List<TextDocument> anchors) {
        List<WorkspaceSymbolInfo> out = new ArrayList<>();
        Set<String> roots = new LinkedHashSet<>();
        for (TextDocument anchor : anchors) {
            HadraProjectState state = HadraProjects.stateFor(anchor);
            if (!roots.add(state.rootId())) {
                continue;
            }
            TextDocument target = anchor;
            if (HadraFormatSupport.isModuleDescriptor(anchor)) {
                target = null;
                for (HadraProjectState.ProjectFile pf : state.projectFiles(anchor)) {
                    if (!HadraFormatSupport.isModuleDescriptor(pf.document)) {
                        target = pf.document;
                        break;
                    }
                }
                if (target == null) {
                    continue;
                }
            }
            HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(target, state);
            Map<String, HLSPCompiler.Symbol> byId = new LinkedHashMap<>();
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                byId.put(s.id, s);
            }
            for (HLSPCompiler.Symbol s : snapshot.symbols()) {
                if (s.sourceName == null || !SYMBOL_KINDS.contains(s.kind) || s.name.isEmpty()
                        || !matches(query, s.name)) {
                    continue;
                }
                TextDocument doc = HadraFormatSupport.documentFor(target, snapshot, s.sourceName);
                if (doc == null || s.selectionEnd > doc.length()) {
                    continue;
                }
                HLSPCompiler.Symbol parent = s.parentId == null ? null : byId.get(s.parentId);
                out.add(new WorkspaceSymbolInfo(s.name, HadraFormatSupport.symbolKind(s.kind),
                        parent == null ? null : parent.name,
                        new Location(s.sourceName, doc.range(s.selectionStart, Math.max(s.selectionEnd, s.selectionStart + 1)))));
            }
        }
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
        out.sort(Comparator
                .comparingInt((WorkspaceSymbolInfo w) -> w.name().toLowerCase(Locale.ROOT).startsWith(q) ? 0 : 1)
                .thenComparing(WorkspaceSymbolInfo::name)
                .thenComparing(w -> w.location().uri()));
        return out.size() > 500 ? new ArrayList<>(out.subList(0, 500)) : out;
    }

    /** Substring, or CamelCase/subsequence match: {@code FB} finds {@code FooBar}. */
    static boolean matches(String query, String name) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        String n = name.toLowerCase(Locale.ROOT);
        if (n.contains(q)) {
            return true;
        }
        int qi = 0;
        for (int i = 0; i < name.length() && qi < q.length(); i++) {
            if (Character.isUpperCase(name.charAt(i)) || i == 0) {
                if (Character.toLowerCase(name.charAt(i)) == q.charAt(qi)) {
                    qi++;
                }
            }
        }
        return qi == q.length();
    }

    // ------------------------------------------------------------------ signature help

    static SignatureHelpResult signatureHelp(TextDocument document, Position position) {
        String m = HadraRename.mask(document.text());
        int offset = Math.min(document.offsetAt(position), m.length());
        int depth = 0;
        int commas = 0;
        int open = -1;
        for (int i = offset - 1; i >= 0; i--) {
            char c = m.charAt(i);
            if (c == ')' || c == ']' || c == '}') {
                depth++;
            } else if (c == '(' || c == '[' || c == '{') {
                if (depth == 0) {
                    if (c != '(') {
                        return null;
                    }
                    open = i;
                    break;
                }
                depth--;
            } else if (depth == 0 && c == ',') {
                commas++;
            } else if (depth == 0 && c == ';') {
                return null;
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
            return null;
        }
        String name = m.substring(nameStart, nameEnd);
        if (NOT_CALLS.contains(name) || isDeclarationHeader(m, nameStart)) {
            return null;
        }
        HadraProjectState state = HadraProjects.stateFor(document);
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(document, state);
        HLSPCompiler.Symbol resolved = snapshot.symbolAt(document.uri(), nameStart);
        List<SignatureHelpResult.Signature> signatures = new ArrayList<>();
        Set<String> labels = new LinkedHashSet<>();
        boolean typeName = Character.isUpperCase(name.charAt(0));
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (!s.name.equals(name)) {
                continue;
            }
            SignatureHelpResult.Signature sig = null;
            if (("method".equals(s.kind) || "function".equals(s.kind) || "constructor".equals(s.kind))
                    && (resolved == null || sameFamily(resolved, s))) {
                sig = fromDetail(snapshot, s);
            } else if (typeName && TYPE_KINDS.contains(s.kind) && s.sourceName != null
                    && (resolved == null || resolved.id.equals(s.id) || sameFamily(resolved, s))) {
                sig = primaryConstructor(snapshot, s);
            }
            if (sig != null && labels.add(sig.label())) {
                signatures.add(sig);
            }
        }
        if (signatures.isEmpty()) {
            return null;
        }
        int active = 0;
        for (int i = 0; i < signatures.size(); i++) {
            if (signatures.get(i).parameters().size() > commas) {
                active = i;
                break;
            }
            active = i;
        }
        return new SignatureHelpResult(signatures, active, commas);
    }

    private static boolean isDeclarationHeader(String m, int nameStart) {
        int ls = m.lastIndexOf('\n', nameStart - 1) + 1;
        return Pattern.compile("(?<![\\w$])(fun|type|def)\\b[^;{}]*$").matcher(m.substring(ls, nameStart)).find();
    }

    private static boolean sameFamily(HLSPCompiler.Symbol a, HLSPCompiler.Symbol b) {
        if (a.id.equals(b.id)) {
            return true;
        }
        boolean aCall = "method".equals(a.kind) || "function".equals(a.kind) || "constructor".equals(a.kind);
        if (!aCall) {
            return false;
        }
        return a.ownerType == null || b.ownerType == null || a.ownerType.equals(b.ownerType);
    }

    static SignatureHelpResult.Signature fromDetail(HLSPCompiler.Snapshot snapshot, HLSPCompiler.Symbol s) {
        if (s.sourceName != null) {
            // declared in the project: show the parameters as written (the model prints lowered type names)
            SignatureHelpResult.Signature written = primaryConstructor(snapshot, s);
            if (written != null) {
                return written;
            }
        }
        String detail = s.detail;
        int open = detail.indexOf('(');
        int close = detail.lastIndexOf(')');
        if (open < 0 || close < open) {
            return null;
        }
        List<String> params = splitParams(detail.substring(open + 1, close));
        if (s.sourceName == null) {
            if ("method".equals(s.kind) && !params.isEmpty()) {
                params.remove(0); // external instance methods list the receiver first
            }
            params.replaceAll(HadraEditing::simpleTypeNames);
        }
        String ret = s.returnType == null || s.returnType.isEmpty() || "constructor".equals(s.kind)
                ? "" : " : " + simpleTypeNames(s.returnType);
        return build(s.name, params, ret);
    }

    static SignatureHelpResult.Signature primaryConstructor(HLSPCompiler.Snapshot snapshot,
                                                                     HLSPCompiler.Symbol type) {
        String text = snapshot.sourceText(type.sourceName);
        if (text == null) {
            return null;
        }
        String m = HadraRename.mask(text);
        int i = Math.min(type.selectionEnd, m.length());
        while (i < m.length() && (Character.isWhitespace(m.charAt(i)) || m.charAt(i) == '<')) {
            if (m.charAt(i) == '<') {
                int depth = 0;
                while (i < m.length()) {
                    char c = m.charAt(i++);
                    depth += c == '<' ? 1 : c == '>' ? -1 : 0;
                    if (depth == 0) {
                        break;
                    }
                }
            } else {
                i++;
            }
        }
        if (i >= m.length() || m.charAt(i) != '(') {
            return null;
        }
        int depth = 0;
        int j = i;
        for (; j < m.length(); j++) {
            char c = m.charAt(j);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth == 0) {
                break;
            }
        }
        if (j >= m.length()) {
            return null;
        }
        return build(type.name, splitParams(text.substring(i + 1, j)), "");
    }

    private static SignatureHelpResult.Signature build(String name, List<String> params, String suffix) {
        StringBuilder label = new StringBuilder(name).append('(');
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < params.size(); i++) {
            if (i > 0) {
                label.append(", ");
            }
            label.append(params.get(i));
            labels.add(params.get(i));
        }
        label.append(')').append(suffix);
        return new SignatureHelpResult.Signature(label.toString(), labels);
    }

    private static List<String> splitParams(String raw) {
        List<String> out = new ArrayList<>();
        int depth = 0;
        StringBuilder cur = new StringBuilder();
        for (char c : raw.toCharArray()) {
            if (c == '<' || c == '(' || c == '[') {
                depth++;
            } else if (c == '>' || c == ')' || c == ']') {
                depth--;
            }
            if (c == ',' && depth == 0) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (!cur.toString().isBlank()) {
            out.add(cur.toString().trim());
        }
        return out;
    }

    private static String simpleTypeNames(String s) {
        return s.replaceAll("\\b(?:[a-z_][\\w$]*\\.)+([A-Z_$][\\w$]*)", "$1");
    }

    // ------------------------------------------------------------------ code actions

    static List<CodeActionItem> codeActions(TextDocument document, Range range, List<Diagnostic> all) {
        List<CodeActionItem> out = new ArrayList<>();
        int from = document.offsetAt(range.start());
        int to = document.offsetAt(range.end());
        for (Diagnostic d : all) {
            int ds = document.offsetAt(d.range().start());
            int de = document.offsetAt(d.range().end());
            if (de < from || ds > to) {
                continue;
            }
            fixesFor(document, d, ds, de, out);
        }
        CodeActionItem organize = organizeImports(document);
        if (organize != null) {
            out.add(organize);
        }
        return out;
    }

    private static void fixesFor(TextDocument document, Diagnostic d, int ds, int de, List<CodeActionItem> out) {
        String code = d.code() == null ? "" : d.code();
        String text = document.text();
        String at = text.substring(Math.min(ds, text.length()), Math.min(de, text.length()));
        switch (code) {
            case "HL-E-OLD-SYNTAX": {
                String replacement = oldSyntaxReplacement(at);
                if (replacement != null) {
                    out.add(fix("Rewrite '" + at + "' to '" + replacement + "'", document, d, ds, de, replacement));
                } else if (at.replaceAll("\\s+", " ").equals("import package")) {
                    int eol = document.lineEndOffset(document.positionAt(ds).line());
                    String line = text.substring(ds, Math.min(eol, text.length())).trim();
                    Matcher m = Pattern.compile("import\\s+package\\s+([\\w.$:#+\\-]+)\\s*;?").matcher(line);
                    if (m.matches()) {
                        String dependency = "def deps \"" + m.group(1) + "\";";
                        out.add(fix("Rewrite to '" + dependency + "'", document, d, ds,
                                Math.min(eol, text.length()), dependency));
                    }
                }
                break;
            }
            case "HL-E-PRIMITIVE": {
                Matcher m = Pattern.compile("write `([^`]+)`").matcher(d.message());
                if (m.find()) {
                    out.add(fix("Replace '" + at + "' with '" + m.group(1) + "'", document, d, ds, de, m.group(1)));
                }
                break;
            }
            case "HL-E-ARRAY-DECLARATOR": {
                Matcher m = ARRAY_DECLARATOR.matcher(at);
                if (m.matches()) {
                    String fixed = m.group(1) + "[" + m.group(3) + "] " + m.group(2);
                    out.add(fix("Move the dimensions to the type: " + fixed, document, d, ds, de, fixed));
                }
                break;
            }
            case "X103": {
                int ls = document.lineStartOffset(document.positionAt(ds).line());
                String rest = text.substring(ds, Math.min(document.lineEndOffset(document.positionAt(ds).line()), text.length()));
                if (rest.matches("(?s)[A-Za-z_][\\w.<>\\[\\],?]*\\s+[A-Za-z_$][\\w$]*\\s*\\(.*")
                        && !NOT_CALLS.contains(at) && text.substring(ls, ds).isBlank()) {
                    out.add(fix("Add 'fun'", document, d, ds, ds, "fun "));
                }
                break;
            }
            case "S000": {
                if (d.message().startsWith("cannot resolve type symbol") && at.matches("[A-Z][\\w$]*")) {
                    for (String fqn : importCandidates(document, at)) {
                        TextEdit edit = insertImport(document, fqn);
                        if (edit != null) {
                            out.add(new CodeActionItem("Import " + fqn, "quickfix",
                                    new WorkspaceEdit(Map.of(document.uri(), List.of(edit))), d));
                        }
                    }
                }
                break;
            }
            default:
                break;
        }
    }

    private static CodeActionItem fix(String title, TextDocument document, Diagnostic d, int s, int e, String newText) {
        return new CodeActionItem(title, "quickfix", new WorkspaceEdit(Map.of(document.uri(),
                List.of(new TextEdit(document.range(s, e), newText)))), d);
    }

    /** Project types and common JDK types with that simple name, outside the current package. */
    private static List<String> importCandidates(TextDocument document, String simple) {
        TreeSet<String> out = new TreeSet<>();
        String own = packageOf(document.text());
        HadraProjectState state = HadraProjects.stateFor(document);
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(document, state);
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if (s.sourceName != null && s.parentId == null && TYPE_KINDS.contains(s.kind)
                    && s.name.equals(simple) && s.ownerType != null && s.ownerType.indexOf('.') > 0) {
                out.add(s.ownerType);
            }
        }
        for (String pkg : JDK_PACKAGES) {
            try {
                Class.forName(pkg + "." + simple, false, HadraEditing.class.getClassLoader());
                out.add(pkg + "." + simple);
            } catch (ClassNotFoundException | LinkageError ignored) {
                // not in that package
            }
        }
        out.removeIf(f -> f.substring(0, f.lastIndexOf('.')).equals(own));
        Set<String> imported = importedTargets(document.text());
        out.removeAll(imported);
        return new ArrayList<>(out);
    }

    private static String packageOf(String text) {
        Matcher m = PACKAGE_STATEMENT.matcher(HadraRename.mask(text));
        return m.find() ? m.group(1) : "";
    }

    private static Set<String> importedTargets(String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = IMPORT_STATEMENT.matcher(HadraRename.mask(text));
        while (m.find()) {
            out.add(m.group(1).replaceAll("\\s+", ""));
        }
        return out;
    }

    static TextEdit insertImport(TextDocument document, String fqn) {
        String masked = HadraRename.mask(document.text());
        String line = "import " + fqn + ";\n";
        Matcher im = IMPORT_STATEMENT.matcher(masked);
        int lastImportEnd = -1;
        while (im.find()) {
            lastImportEnd = im.end();
        }
        if (lastImportEnd >= 0) {
            String before = document.text().substring(0, lastImportEnd);
            String insert = before.endsWith("\n") ? line : "\n" + line;
            return new TextEdit(document.range(lastImportEnd, lastImportEnd), insert);
        }
        Matcher pm = PACKAGE_STATEMENT.matcher(masked);
        if (pm.find()) {
            int e = pm.end();
            String before = document.text().substring(0, e);
            return new TextEdit(document.range(e, e), (before.endsWith("\n") ? "" : "\n") + "\n" + line);
        }
        return new TextEdit(document.range(0, 0), line + "\n");
    }

    /** Removes unused and duplicate imports and sorts the rest, when the import block is contiguous. */
    static CodeActionItem organizeImports(TextDocument document) {
        String text = document.text();
        String masked = HadraRename.mask(text);
        Matcher im = IMPORT_STATEMENT.matcher(masked);
        List<int[]> spans = new ArrayList<>();
        List<String[]> imports = new ArrayList<>();
        while (im.find()) {
            spans.add(new int[]{im.start(), im.end()});
            imports.add(new String[]{im.group(1).replaceAll("\\s+", ""), im.group(2)});
        }
        if (spans.isEmpty()) {
            return null;
        }
        int start = spans.get(0)[0];
        int end = spans.get(spans.size() - 1)[1];
        if (!masked.substring(start, end).replaceAll("(?m)^[ \\t]*import[^;]*;[ \\t]*$", "").isBlank()) {
            return null; // something else (a comment, code) between the imports: leave it alone
        }
        StringBuilder body = new StringBuilder(masked);
        for (int[] s : spans) {
            for (int k = s[0]; k < s[1]; k++) {
                if (body.charAt(k) != '\n') {
                    body.setCharAt(k, ' ');
                }
            }
        }
        String code = body.toString();
        TreeSet<String> kept = new TreeSet<>();
        for (String[] imp : imports) {
            String target = imp[0];
            String simple = imp[1] != null ? imp[1] : target.substring(target.lastIndexOf('.') + 1);
            boolean opaque = target.endsWith("*") || target.contains("@") || target.contains("(");
            boolean used = opaque || Pattern.compile("(?<![\\w$.])" + Pattern.quote(simple) + "(?![\\w$])")
                    .matcher(code).find();
            if (used) {
                kept.add(imp[1] != null ? target + " as " + imp[1] : target);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String k : kept) {
            sb.append("import ").append(k).append(";\n");
        }
        String original = text.substring(start, end);
        String replacement = sb.toString();
        if (!original.endsWith("\n") && replacement.endsWith("\n")) {
            replacement = replacement.substring(0, replacement.length() - 1);
        }
        if (original.equals(replacement)) {
            return null;
        }
        return new CodeActionItem("Organize imports", "source.organizeImports",
                new WorkspaceEdit(Map.of(document.uri(),
                        List.of(new TextEdit(document.range(start, end), replacement)))), null);
    }

    // ------------------------------------------------------------------ inlay hints

    private static final Map<String, String> DIALECT_TYPES = Map.of("int", "Int", "long", "Long", "short", "Short",
            "byte", "Byte", "char", "Char", "boolean", "Bool", "double", "Double", "float", "Float", "void", "Void");

    /** Parameter names before call arguments, and inferred types after {@code val}/{@code var} names. */
    static List<InlayHintInfo> inlayHints(TextDocument document, Range range) {
        String text = document.text();
        String m = HadraRename.mask(text);
        int from = document.offsetAt(range.start());
        int to = document.offsetAt(range.end());
        HLSPCompiler.Snapshot snapshot = HadraFormatSupport.compile(document, HadraProjects.stateFor(document));
        HadraRename.Hierarchy h = new HadraRename.Hierarchy(snapshot);
        List<InlayHintInfo> out = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        for (HLSPCompiler.Symbol s : snapshot.symbols()) {
            if ("variable".equals(s.kind) && document.uri().equals(s.sourceName) && s.returnType != null
                    && !s.returnType.isEmpty() && s.selectionStart >= from && s.selectionEnd <= to
                    && s.selectionEnd <= m.length()
                    && Pattern.compile("(?<![\\w$])(?:val|var)\\s+$").matcher(
                            m.substring(Math.max(0, s.selectionStart - 12), s.selectionStart)).find()) {
                out.add(new InlayHintInfo(document.positionAt(s.selectionEnd), ": " + dialectType(s.returnType), "type"));
                continue;
            }
            boolean callable = "method".equals(s.kind) || "function".equals(s.kind) || "constructor".equals(s.kind)
                    || TYPE_KINDS.contains(s.kind);
            if (!callable) {
                continue;
            }
            for (HLSPCompiler.Occurrence occ : snapshot.occurrencesOf(s.id, false)) {
                if (!document.uri().equals(occ.sourceName) || occ.start > to) {
                    continue; // arguments of a call that starts before the range may still be inside it
                }
                int arity = HadraRename.callArity(text, occ.end);
                if (arity <= 0) {
                    continue;
                }
                HLSPCompiler.Symbol c = HadraRename.canonical(snapshot, s);
                if ("method".equals(c.kind) && c.parentId != null || "function".equals(c.kind) && c.sourceName != null) {
                    c = h.methodFor(occ, c, arity);
                }
                if (c.sourceName == null) {
                    continue; // library: parameter names are not known
                }
                SignatureHelpResult.Signature sig = TYPE_KINDS.contains(c.kind)
                        ? primaryConstructor(snapshot, c) : fromDetail(snapshot, c);
                if (sig == null || sig.parameters().size() != arity) {
                    continue;
                }
                List<int[]> args = argumentSpans(text, m, occ.end);
                for (int k = 0; k < args.size() && k < arity; k++) {
                    int[] arg = args.get(k);
                    String param = sig.parameters().get(k);
                    String name = param.substring(param.lastIndexOf(' ') + 1).replace("...", "");
                    String argText = text.substring(arg[0], arg[1]).trim();
                    if (name.isEmpty() || argText.equals(name) || argText.matches("[\\w$]+\\s*=(?!=).*")
                            || !seen.add(arg[0])) {
                        continue;
                    }
                    if (arg[0] >= from && arg[0] <= to) {
                        out.add(new InlayHintInfo(document.positionAt(arg[0]), name + ":", "parameter"));
                    }
                }
            }
        }
        out.sort(Comparator.comparingInt((InlayHintInfo i) -> i.position().line())
                .thenComparingInt(i -> i.position().character()));
        return out;
    }

    /** [start,end) of each top-level argument of the call whose name ends at {@code nameEnd}. */
    private static List<int[]> argumentSpans(String text, String m, int nameEnd) {
        List<int[]> out = new ArrayList<>();
        int i = nameEnd;
        while (i < m.length() && Character.isWhitespace(m.charAt(i))) {
            i++;
        }
        if (i >= m.length() || m.charAt(i) != '(') {
            return out;
        }
        int depth = 0;
        int start = -1;
        for (; i < m.length(); i++) {
            char c = m.charAt(i);
            if (c == '(' || c == '[' || c == '{') {
                depth++;
                if (depth == 1) {
                    start = i + 1;
                }
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                if (depth == 0) {
                    addSpan(out, text, start, i);
                    break;
                }
            } else if (c == ',' && depth == 1) {
                addSpan(out, text, start, i);
                start = i + 1;
            }
        }
        return out;
    }

    private static void addSpan(List<int[]> out, String text, int start, int end) {
        while (start < end && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        if (start < end) {
            out.add(new int[]{start, end});
        }
    }

    private static String dialectType(String type) {
        String mapped = DIALECT_TYPES.get(type);
        return mapped != null ? mapped : simpleTypeNames(type);
    }
}
