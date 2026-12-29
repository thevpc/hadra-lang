package net.hl.compiler.lsp;

import net.hl.compiler.HL;
import net.hl.compiler.ast.*;
import net.hl.compiler.core.*;
import net.hl.compiler.core.elements.*;
import net.hl.compiler.core.invokables.HLJCompilerContext;
import net.hl.compiler.core.types.HLJTypes;
import net.hl.compiler.index.HIndexerImpl;
import net.hl.compiler.module.HModuleBlock;
import net.hl.compiler.parser.HConstructRegistry;
import net.hl.compiler.parser.HDialectV1;
import net.hl.compiler.parser.HTemplateExpander;
import net.hl.compiler.stages.*;
import net.hl.compiler.utils.HNodeUtils;
import net.hl.compiler.utils.HSharedUtils;
import net.thevpc.jeep.*;
import net.thevpc.jeep.core.JIndexQuery;
import net.thevpc.jeep.DefaultJCompilerLog;
import net.thevpc.jeep.JTokenConfigBuilder;
import net.thevpc.jeep.JTokenType;
import net.thevpc.jeep.JTokenizer;
import net.thevpc.jeep.JTokens;
import net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader;
import net.thevpc.jeep.impl.functions.JSignature;
import net.thevpc.jeep.impl.index.mem.JIndexStoreMemory;
import net.thevpc.jeep.impl.tokens.JTokensStringFormatPlain;
import net.thevpc.jeep.log.JSourceMessage;
import net.thevpc.jeep.source.JTextSource;
import net.thevpc.jeep.source.JTextSourceFactory;
import net.thevpc.jeep.source.JTextSourceToken;
import net.thevpc.jeep.core.tokens.JTokenDef;
import net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader;
import java.io.StringReader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import java.util.*;

/**
 * Compiler-backed IDE/LSP model for HadraLang. The language server calls this
 * class instead of reimplementing tokenizer/parser semantics: symbols,
 * occurrences, definition, references, rename and completion are derived from
 * the compiler AST, resolved elements and type index.
 *
 * <p>This API intentionally depends on hadra-build-tool itself; when the
 * compiler evolves (new constructs, dialect changes, better element locations)
 * the IDE model follows automatically.</p>
 */
public final class HLSPCompiler {

    public static final class Source {
        public final String name;
        public final String text;

        public Source(String name, String text) {
            this.name = name == null ? "<memory>" : name;
            this.text = text == null ? "" : text;
        }
    }

    public static final class Diagnostic {
        public final String sourceName;
        public final String code;
        public final String message;
        public final int start;
        public final int end;
        public final boolean error;

        Diagnostic(String sourceName, String code, String message, int start, int end, boolean error) {
            this.sourceName = sourceName;
            this.code = code;
            this.message = message;
            this.start = start;
            this.end = end;
            this.error = error;
        }
    }

    public static final class Symbol {
        public final String id;
        public final String name;
        public final String kind;
        public final String detail;
        public final String sourceName;
        public final String parentId;
        public final String ownerType;
        public final String returnType;
        public final int start;
        public final int end;
        public final int selectionStart;
        public final int selectionEnd;
        public final int arity;
        public final boolean outline;

        Symbol(String id, String name, String kind, String detail, String sourceName, String parentId,
               String ownerType, String returnType, int start, int end, int selectionStart, int selectionEnd,
               int arity, boolean outline) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.kind = kind;
            this.detail = detail == null ? "" : detail;
            this.sourceName = sourceName;
            this.parentId = parentId;
            this.ownerType = ownerType;
            this.returnType = returnType;
            this.start = start;
            this.end = end;
            this.selectionStart = selectionStart;
            this.selectionEnd = selectionEnd;
            this.arity = arity;
            this.outline = outline;
        }
    }

    public static final class Occurrence {
        public final String sourceName;
        public final int start;
        public final int end;
        public final String declarationId;
        public final boolean declaration;

        Occurrence(String sourceName, int start, int end, String declarationId, boolean declaration) {
            this.sourceName = sourceName;
            this.start = start;
            this.end = end;
            this.declarationId = declarationId;
            this.declaration = declaration;
        }
    }

    public static final class CompletionItem {
        public final String label;
        public final String insertText;
        public final String detail;
        public final String documentation;
        public final String kind;

        CompletionItem(String label, String insertText, String detail, String documentation, String kind) {
            this.label = label == null ? "" : label;
            this.insertText = insertText == null ? this.label : insertText;
            this.detail = detail == null ? "" : detail;
            this.documentation = documentation == null ? "" : documentation;
            this.kind = kind == null ? "text" : kind;
        }
    }

    public static final class Token {
        public final String text;
        public final int start;
        public final int end;
        public final String kind;

        Token(String text, int start, int end, String kind) {
            this.text = text == null ? "" : text;
            this.start = start;
            this.end = end;
            this.kind = kind == null ? "other" : kind;
        }
    }

    public static final class Snapshot {
        private final List<Source> sources;
        private final Map<String, String> sourceTexts;
        private final Map<String, JCompilationUnit> unitsByName;
        private final List<Diagnostic> diagnostics;
        private final List<Symbol> symbols;
        private final Map<String, Symbol> symbolsById;
        private final List<Occurrence> occurrences;
        private final Map<String, List<Symbol>> symbolsByDeclKey;
        private final HadraLanguage language;
        private final HIndexerImpl indexer;
        private final String rootId;
        private final Map<String, SourceMapping> mappings;

        Snapshot(List<Source> sources, Map<String, String> sourceTexts,
                 Map<String, JCompilationUnit> unitsByName, List<Diagnostic> diagnostics,
                 List<Symbol> symbols, Map<String, Symbol> symbolsById, List<Occurrence> occurrences,
                 Map<String, List<Symbol>> symbolsByDeclKey,
                 HadraLanguage language, HIndexerImpl indexer, String rootId,
                 Map<String, SourceMapping> mappings) {
            this.sources = sources;
            this.sourceTexts = sourceTexts;
            this.unitsByName = unitsByName;
            this.diagnostics = diagnostics;
            this.symbols = symbols;
            this.symbolsById = symbolsById;
            this.occurrences = occurrences;
            this.symbolsByDeclKey = symbolsByDeclKey;
            this.language = language;
            this.indexer = indexer;
            this.rootId = rootId;
            this.mappings = mappings;
        }

        public List<Source> sources() {
            return sources;
        }

        public String sourceText(String sourceName) {
            return sourceTexts.get(sourceName);
        }

        public List<Diagnostic> diagnostics() {
            return diagnostics;
        }

        public List<Diagnostic> diagnosticsFor(String sourceName) {
            List<Diagnostic> out = new ArrayList<>();
            for (Diagnostic d : diagnostics) {
                if (d.sourceName == null || d.sourceName.equals(sourceName)) {
                    out.add(d);
                }
            }
            return out;
        }

        public List<Symbol> symbols() {
            return symbols;
        }

        public List<Symbol> documentSymbols(String sourceName) {
            List<Symbol> out = new ArrayList<>();
            for (Symbol s : symbols) {
                if (s.outline && sourceName != null && sourceName.equals(s.sourceName)) {
                    out.add(s);
                }
            }
            return out;
        }

        public Occurrence occurrenceAt(String sourceName, int offset) {
            Occurrence best = null;
            for (Occurrence o : occurrences) {
                if (!sourceName.equals(o.sourceName) || o.declarationId == null) {
                    continue;
                }
                if (offset >= o.start && offset <= o.end) {
                    if (best == null || (o.end - o.start) < (best.end - best.start)) {
                        best = o;
                    }
                    if (o.start <= offset && offset < o.end) {
                        best = o;
                    }
                }
            }
            return best;
        }

        public Symbol symbolAt(String sourceName, int offset) {
            Occurrence best = occurrenceAt(sourceName, offset);
            return best == null ? null : symbolsById.get(best.declarationId);
        }

        public synchronized List<Token> tokens(String sourceName) {
            String text = sourceTexts.get(sourceName);
            if (text == null || text.isEmpty()) {
                return new ArrayList<>();
            }
            return tokenize(language, text);
        }

        private static int tokenStart(JToken token, int fallback) {
            if (token == null) {
                return Math.max(0, fallback);
            }
            return (int) Math.max(0, token.getStartCharacterNumber());
        }

        private static int tokenEnd(JToken token, int fallback) {
            if (token == null) {
                return Math.max(0, fallback);
            }
            return (int) Math.max(token.getStartCharacterNumber(), token.getEndCharacterNumber());
        }

        private static String tokenKind(JToken token) {
            if (token == null) {
                return "other";
            }
            if (token.isError()) {
                return "error";
            }
            if (token.def != null) {
                int ttype = token.def.ttype;
                switch (ttype) {
                    case JTokenType.TT_WHITESPACE:
                        return "whitespace";
                    case JTokenType.TT_LINE_COMMENTS:
                    case JTokenType.TT_BLOCK_COMMENTS:
                        return "comment";
                    case JTokenType.TT_NUMBER:
                        return "number";
                    case JTokenType.TT_KEYWORD:
                        return "keyword";
                    case JTokenType.TT_IDENTIFIER:
                    case JTokenType.TT_DOLLAR_VAR:
                        return "identifier";
                    case JTokenType.TT_OPERATOR:
                        return "operator";
                    case JTokenType.TT_SEPARATOR:
                    case JTokenType.TT_GROUP_SEPARATOR:
                        return "separator";
                    case JTokenType.TT_STRING:
                    case JTokenType.TT_TEMPORAL:
                    case JTokenType.TT_REGEX:
                    case JTokenType.TT_STRING_INTERP:
                        return "string";
                    default:
                        break;
                }
                if (token.def.id == HTokenId.LEFT_CURLY_BRACKET
                        || token.def.id == HTokenId.STRING_INTERP_DOLLAR_START
                        || token.def.id == HTokenId.STRING_INTERP_DOLLAR_END) {
                    return "separator";
                }
            }
            String image = token.image;
            if (image != null && image.trim().isEmpty()) {
                return "whitespace";
            }
            return "other";
        }

        public List<Occurrence> occurrencesOf(String declarationId, boolean includeDeclaration) {
            List<Occurrence> out = new ArrayList<>();
            if (declarationId == null) {
                return out;
            }
            for (Occurrence o : occurrences) {
                if (!declarationId.equals(o.declarationId)) {
                    continue;
                }
                if (!includeDeclaration && o.declaration) {
                    continue;
                }
                out.add(o);
            }
            return out;
        }

        public synchronized List<CompletionItem> complete(String sourceName, int offset) {
            Map<String, CompletionItem> result = new LinkedHashMap<>();
            JCompilationUnit unit = unitsByName.get(sourceName);
            SourceMapping mapping = mappings.get(sourceName);
            int compiledOffset = mapping == null ? offset : mapping.toCompiled(offset);
            if (unit != null) {
                try {
                    HCompletion completion = new HCompletion(
                            new DefaultHLProjectContext(language, indexer, rootId));
                    completion.setCompilationUnit(unit);
                    for (JCompletionProposal p : completion.findProposals(compiledOffset, 0)) {
                        if (p == null || p.name() == null || p.name().isEmpty()) {
                            continue;
                        }
                        String label = p.name();
                        String insert = p.insertPrefix() == null || p.insertPrefix().isEmpty()
                                ? label : p.insertPrefix();
                        String detail = "";
                        try {
                            if (p.getLhsHtml() != null) {
                                detail = JTokensStringFormatPlain.INSTANCE.format(p.getLhsHtml());
                            }
                        } catch (Throwable ignored) {
                            detail = "";
                        }
                        CompletionItem item = new CompletionItem(label, insert, detail,
                                detail, kindForCategory(p.category()));
                        result.putIfAbsent(item.kind + "|" + item.label + "|" + item.insertText, item);
                    }
                } catch (Throwable ignored) {
                    // fall through to compiler symbol completion
                }
            }
            // Compiler AST/index symbols supplement completion when the incremental
            // HCompletion engine returns only a subset (common on incomplete input).
            String text = sourceTexts.get(sourceName);
            String prefix = "";
            if (text != null) {
                int start = Math.max(0, Math.min(offset, text.length()));
                while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
                    start--;
                }
                prefix = text.substring(start, Math.max(start, Math.min(offset, text.length())));
            }
            for (Symbol s : symbols) {
                if (s.name == null || !s.name.startsWith(prefix)) {
                    continue;
                }
                String kind;
                if ("class".equals(s.kind) || "interface".equals(s.kind) || "enum".equals(s.kind)
                        || "struct".equals(s.kind)) {
                    kind = s.kind;
                } else if ("method".equals(s.kind) || "function".equals(s.kind)) {
                    kind = "method";
                } else if ("constructor".equals(s.kind)) {
                    kind = "constructor";
                } else if ("field".equals(s.kind)) {
                    kind = "field";
                } else if ("typeParameter".equals(s.kind)) {
                    kind = "typeParameter";
                } else {
                    if (s.outline) {
                        kind = "variable";
                    } else {
                        continue;
                    }
                }
                String insert = ("method".equals(kind) || "constructor".equals(kind)) ? s.name + "(" : s.name;
                CompletionItem item = new CompletionItem(s.name, insert, s.detail, s.detail, kind);
                result.putIfAbsent(item.kind + "|" + item.label + "|" + item.insertText, item);
            }
            addCompilerKeywords(language, prefix, result);
            addStdlibCompletions(language, prefix, result);
            return new ArrayList<>(result.values());
        }

        private static void addCompilerKeywords(HadraLanguage language, String prefix,
                                                 Map<String, CompletionItem> result) {
            try {
                JTokenizer tokenizer = language.tokens().of(new DefaultJTokenizerReader(new StringReader("")));
                for (JTokenDef def : tokenizer.getTokenDefinitions()) {
                    if (def == null || def.ttype != JTokenType.TT_KEYWORD || def.imageLayout == null) {
                        continue;
                    }
                    String kw = def.imageLayout.trim();
                    if (kw.isEmpty() || !kw.matches("[A-Za-z_][A-Za-z0-9_]*")
                            || !kw.startsWith(prefix)) {
                        continue;
                    }
                    CompletionItem item = new CompletionItem(kw, kw, "keyword", "keyword", "keyword");
                    result.putIfAbsent(item.kind + "|" + item.label + "|" + item.insertText, item);
                }
            } catch (Throwable ignored) {
            }
            String[] core = {"var", "val", "fun", "class", "interface", "return",
                    "if", "else", "for", "while", "switch", "try", "catch", "this", "super"};
            for (String kw : core) {
                if (kw.startsWith(prefix)) {
                    CompletionItem item = new CompletionItem(kw, kw, "keyword", "keyword", "keyword");
                    result.putIfAbsent(item.kind + "|" + item.label + "|" + item.insertText, item);
                }
            }
        }

        private static void addStdlibCompletions(HadraLanguage language, String prefix,
                                                 Map<String, CompletionItem> result) {
            try {
                Class<?> cls = Class.forName("net.hl.lang.HDefaults", true,
                        language.getClass().getClassLoader());
                for (Method method : cls.getMethods()) {
                    if (!Modifier.isPublic(method.getModifiers())
                            || !Modifier.isStatic(method.getModifiers())
                            || method.getDeclaringClass() != cls
                            || method.isSynthetic()
                            || method.getName().startsWith("_")
                            || !method.getName().startsWith(prefix)) {
                        continue;
                    }
                    StringBuilder params = new StringBuilder();
                    Class<?>[] types = method.getParameterTypes();
                    for (int i = 0; i < types.length; i++) {
                        if (i > 0) {
                            params.append(", ");
                        }
                        params.append(types[i].getSimpleName());
                    }
                    String ret = method.getReturnType().getSimpleName();
                    String lhs = method.getName() + "(" + params + ")";
                    String detail = "void".equals(ret) || "void".equals(method.getReturnType().getName())
                            ? lhs : lhs + " : " + ret;
                    CompletionItem item = new CompletionItem(method.getName(), method.getName() + "(",
                            detail, "stdlib " + detail, "method");
                    result.putIfAbsent(item.kind + "|" + item.label + "|" + item.insertText, item);
                }
            } catch (Throwable ignored) {
            }
        }

        private static String kindForCategory(int category) {
            switch (category) {
                case HCompletionProposals.CAT_CLASS:
                    return "class";
                case HCompletionProposals.CAT_METHOD:
                    return "method";
                case HCompletionProposals.CAT_CONSTRUCTOR:
                    return "constructor";
                case HCompletionProposals.CAT_FIELD:
                    return "field";
                case HCompletionProposals.CAT_KEYWORD:
                    return "keyword";
                case HCompletionProposals.CAT_MODULE:
                case HCompletionProposals.CAT_PACKAGE:
                    return "module";
                case HCompletionProposals.CAT_VARIABLE:
                case HCompletionProposals.CAT_PARAMETER:
                    return "variable";
                default:
                    return "text";
            }
        }
    }

    /**
     * Maps positions between the LSP source text and the compiler text after
     * dialect rewriting (and template expansion). Template expansion appends
     * generated declarations after the original text, so the original prefix
     * keeps the dialect map.
     */
    static final class SourceMapping {
        final String name;
        final String originalText;
        final String dialectText;
        final HDialectV1.MappedText dialect;

        SourceMapping(String name, String originalText, HDialectV1.MappedText dialect) {
            this.name = name;
            this.originalText = originalText == null ? "" : originalText;
            this.dialect = dialect == null ? HDialectV1.MappedText.identity(this.originalText) : dialect;
            this.dialectText = this.dialect.text;
        }

        int toOriginal(int compiledOffset) {
            int off = Math.max(0, compiledOffset);
            if (off <= dialectText.length()) {
                int mapped = dialect.toOriginal(off);
                return Math.max(0, Math.min(mapped, originalText.length()));
            }
            return originalText.length();
        }

        int toCompiled(int originalOffset) {
            int off = Math.max(0, Math.min(originalOffset, originalText.length()));
            int mapped = dialect.toRewritten(off);
            return Math.max(0, Math.min(mapped, dialectText.length()));
        }

        boolean isGenerated(int compiledOffset) {
            return compiledOffset > dialectText.length();
        }
    }

    private HLSPCompiler() {
    }

    private static List<Token> tokenize(HadraLanguage language, String text) {
        List<Token> out = new ArrayList<>();
        if (language == null || text == null || text.isEmpty()) {
            return out;
        }
        try {
            JTokens api = language.tokens();
            JTokenizer tokenizer = api.of(new DefaultJTokenizerReader(new StringReader(text)),
                    new JTokenConfigBuilder(api.config()));
            int guard = text.length() * 4 + 1000;
            while (out.size() < guard) {
                JToken token = tokenizer.next();
                if (token == null || token.isEOF()) {
                    break;
                }
                int start = (int) Math.max(0, token.getStartCharacterNumber());
                int end = (int) Math.max(start, token.getEndCharacterNumber());
                if (start >= text.length()) {
                    break;
                }
                if (end <= start) {
                    end = Math.min(text.length(), start + 1);
                }
                end = Math.min(end, text.length());
                start = Math.max(0, Math.min(start, end));
                if (end <= start) {
                    break;
                }
                out.add(new Token(text.substring(start, end), start, end, Snapshot.tokenKind(token)));
            }
        } catch (Throwable ignored) {
            // return tokens scanned so far
        }
        markContextualKeywords(out);
        return out;
    }

    /**
     * `type` is a keyword only where a declaration follows (`type Complex(...)`): the tokenizer reads it as an
     * identifier, so a `type` directly followed by a name, and not a member access, is marked as a keyword.
     */
    private static void markContextualKeywords(List<Token> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (!t.text.equals("type") || !t.kind.equals("identifier")) {
                continue;
            }
            Token prev = null;
            for (int k = i - 1; k >= 0 && prev == null; k--) {
                if (!tokens.get(k).kind.equals("whitespace")) {
                    prev = tokens.get(k);
                }
            }
            Token next = null;
            for (int k = i + 1; k < tokens.size() && next == null; k++) {
                if (!tokens.get(k).kind.equals("whitespace")) {
                    next = tokens.get(k);
                }
            }
            if ((prev == null || !prev.text.equals(".")) && next != null && next.kind.equals("identifier")
                    && next.start > t.end - 0) {
                tokens.set(i, new Token(t.text, t.start, t.end, "keyword"));
            }
        }
    }

    /**
     * Conservative compiler-token-based indentation formatter: preserves every
     * token and line break, normalizes leading indentation from brace nesting
     * (and trims trailing spaces/tabs). Returns null when nothing changes.
     */
    public static String formatSource(HadraLanguage language, Source source, int tabSize,
                                      boolean insertSpaces) {
        if (source == null || source.text == null || source.text.isEmpty()) {
            return null;
        }
        String text = source.text;
        int size = Math.max(1, tabSize);
        String unit = insertSpaces ? " ".repeat(size) : "\t";
        List<Token> tokens = tokenize(language, text);
        StringBuilder sb = new StringBuilder(text.length());
        int depth = 0;
        int lineStart = 0;
        int tokenIdx = 0;
        int len = text.length();
        while (lineStart < len) {
            int nl = text.indexOf('\n', lineStart);
            int lineEnd = nl < 0 ? len : nl;
            int contentEnd = lineEnd;
            boolean cr = contentEnd > lineStart && text.charAt(contentEnd - 1) == '\r';
            if (cr) {
                contentEnd--;
            }
            int firstNon = lineStart;
            while (firstNon < contentEnd
                    && (text.charAt(firstNon) == ' ' || text.charAt(firstNon) == '\t')) {
                firstNon++;
            }
            while (tokenIdx < tokens.size() && tokens.get(tokenIdx).end <= lineStart) {
                tokenIdx++;
            }
            int scanIdx = tokenIdx;
            int firstTokenInLine = -1;
            for (int k = scanIdx; k < tokens.size() && tokens.get(k).start < contentEnd; k++) {
                Token t = tokens.get(k);
                if (t.end <= lineStart) {
                    continue;
                }
                if (firstTokenInLine < 0 && t.start >= firstNon) {
                    firstTokenInLine = k;
                }
            }
            boolean closingLead = firstTokenInLine >= 0
                    && tokens.get(firstTokenInLine).kind.equals("separator")
                    && tokens.get(firstTokenInLine).text.equals("}");
            int lineDepth = Math.max(0, depth - (closingLead ? 1 : 0));
            boolean blank = firstNon >= contentEnd;
            if (!blank) {
                sb.append(unit.repeat(lineDepth));
                int trimmedEnd = contentEnd;
                while (trimmedEnd > firstNon
                        && (text.charAt(trimmedEnd - 1) == ' '
                        || text.charAt(trimmedEnd - 1) == '\t')) {
                    trimmedEnd--;
                }
                sb.append(text, firstNon, trimmedEnd);
            }
            if (cr) {
                sb.append('\r');
            }
            if (nl >= 0) {
                sb.append('\n');
            }
            for (int k = scanIdx; k < tokens.size() && tokens.get(k).start < contentEnd; k++) {
                Token t = tokens.get(k);
                if (t.end <= lineStart || !t.kind.equals("separator")) {
                    continue;
                }
                if (t.text.equals("{")) {
                    depth++;
                } else if (t.text.equals("}")) {
                    depth = Math.max(0, depth - 1);
                }
            }
            tokenIdx = scanIdx;
            if (nl < 0) {
                break;
            }
            lineStart = nl + 1;
        }
        String formatted = sb.toString();
        return formatted.equals(text) ? null : formatted;
    }

    /**
     * Validates a Standard Dialect v1 module descriptor (`module.hl` with a
     * `def module` header) through the compiler's {@code HModuleBlock} parser,
     * returning compiler-positioned diagnostics without running the code
     * compiler stages (dependencies are build metadata, not code).
     */
    /**
     * Compiler-backed outline for a `module.hl` descriptor: the module root
     * (identity) and its top-level sections, with ranges from HModuleBlock.
     */
    public static List<Symbol> moduleSymbols(Source source) {
        if (source == null || source.text == null || source.text.isBlank()) {
            return Collections.emptyList();
        }
        HModuleBlock block;
        try {
            block = HModuleBlock.parseHeader(source.text);
        } catch (RuntimeException ex) {
            return Collections.emptyList();
        }
        if (block == null) {
            return Collections.emptyList();
        }
        List<Symbol> out = new ArrayList<>();
        String name = block.identity == null || block.identity.artifact == null
                || block.identity.artifact.isEmpty() ? "module" : block.identity.artifact;
        String detail = block.identity == null ? "module descriptor"
                : "module " + block.identity;
        int start = block.start < 0 ? 0 : block.start;
        int end = block.end < start ? start : block.end;
        int selStart = block.identityStart >= start ? block.identityStart : start;
        int selEnd = block.identityEnd > selStart ? block.identityEnd
                : Math.min(end, selStart + name.length());
        out.add(new Symbol("m1", name, "module", detail, source.name, null, null, "",
                start, end, selStart, selEnd, -1, true));
        int next = 1;
        Map<String, String> sectionIds = new LinkedHashMap<>();
        for (HModuleBlock.Section section : block.sections) {
            String id = "m" + (++next);
            int sectionStart = Math.max(0, section.start);
            int sectionEnd = Math.max(sectionStart, section.end);
            int sectionSelEnd = Math.min(sectionEnd, sectionStart + section.name.length());
            out.add(new Symbol(id, section.name, "section", section.name, source.name,
                    "m1", null, "", sectionStart, sectionEnd,
                    sectionStart, sectionSelEnd, -1, true));
            sectionIds.put(section.name, id);
        }
        for (HModuleBlock.Dep dep : block.deps) {
            if (dep.coordinate == null) {
                continue;
            }
            String depDetail = "dependency " + dep.coordinate
                    + (dep.optional ? " (optional)" : "")
                    + ("compile".equals(dep.scope) ? "" : " for " + dep.scope);
            addModuleEntry(out, next++, source.name, sectionIds.get("deps"),
                    dep.coordinate.ga(), "dependency", depDetail, dep.start, dep.end);
        }
        for (HModuleBlock.ModuleEntry entry : block.moduleEntries) {
            addModuleEntry(out, next++, source.name, sectionIds.get("modules"),
                    entry.name, "moduleReference", "module " + entry.name, entry.start, entry.end);
        }
        for (HModuleBlock.PropEntry prop : block.propEntries) {
            addModuleEntry(out, next++, source.name, sectionIds.get("props"),
                    prop.name, "property",
                    prop.name + (prop.defaultOnly ? " ?= " : " = ") + prop.value,
                    prop.start, prop.end);
        }
        for (HModuleBlock.Version version : block.versions) {
            String versionDetail = version.value == null ? "BOM import " + version.key
                    : version.key + (version.defaultOnly ? " ?= " : " = ") + version.value;
            addModuleEntry(out, next++, source.name, sectionIds.get("versions"),
                    version.key, "version", versionDetail, version.start, version.end);
        }
        for (HModuleBlock.Repo repo : block.repositories) {
            String repoDetail = (repo.excluded ? "excluded repository " : "repository ") + repo.url;
            addModuleEntry(out, next++, source.name, sectionIds.get("repositories"),
                    repo.url, "repository", repoDetail, repo.start, repo.end);
        }
        for (HModuleBlock.InfoEntry info : block.infoEntries) {
            addModuleEntry(out, next++, source.name, sectionIds.get("info"),
                    info.key, "info", info.key + " = " + info.value, info.start, info.end);
        }
        if (block.maven != null) {
            addModuleEntry(out, next++, source.name, sectionIds.get("maven"),
                    "maven", "maven", "maven fragment", block.mavenStart, block.mavenEnd);
        }
        return out;
    }

    /** Innermost module symbol (section/entry/module root) containing the offset. */
    public static Symbol moduleSymbolAt(Source source, int offset) {
        Symbol best = null;
        for (Symbol symbol : moduleSymbols(source)) {
            if (offset >= symbol.start && offset <= symbol.end) {
                if (best == null || (symbol.end - symbol.start) < (best.end - best.start)) {
                    best = symbol;
                }
            }
        }
        return best;
    }

    /** Semantic token ranges derived from the compiler's module descriptor model. */
    public static List<Token> moduleTokens(Source source) {
        if (source == null || source.text == null || source.text.isBlank()) {
            return Collections.emptyList();
        }
        HModuleBlock block;
        try {
            block = HModuleBlock.parseHeader(source.text);
        } catch (RuntimeException ex) {
            return Collections.emptyList();
        }
        if (block == null) {
            return Collections.emptyList();
        }
        List<Token> out = new ArrayList<>();
        addModuleToken(out, source.text, block.identityStart, block.identityEnd, "string");
        for (HModuleBlock.Section section : block.sections) {
            addModuleToken(out, source.text, section.start,
                    Math.min(section.end, section.start + section.name.length()), "keyword");
        }
        for (HModuleBlock.Dep dep : block.deps) {
            addModuleToken(out, source.text, dep.start, dep.end, "namespace");
        }
        for (HModuleBlock.ModuleEntry entry : block.moduleEntries) {
            addModuleToken(out, source.text, entry.nameStart, entry.nameEnd, "namespace");
        }
        for (HModuleBlock.PropEntry prop : block.propEntries) {
            addModuleToken(out, source.text, prop.start, prop.nameEnd, "property");
        }
        for (HModuleBlock.Version version : block.versions) {
            addModuleToken(out, source.text, version.keyStart, version.keyEnd, "string");
        }
        for (HModuleBlock.Repo repo : block.repositories) {
            addModuleToken(out, source.text, repo.urlStart, repo.urlEnd, "string");
        }
        for (HModuleBlock.InfoEntry info : block.infoEntries) {
            addModuleToken(out, source.text, info.start, info.keyEnd, "property");
        }
        addModuleToken(out, source.text, block.mavenStart, block.mavenEnd, "string");
        return out;
    }

    private static void addModuleToken(List<Token> out, String text, int start, int end, String kind) {
        if (start < 0 || end <= start || start >= text.length()) {
            return;
        }
        int e = Math.min(end, text.length());
        if (e <= start) {
            return;
        }
        out.add(new Token(text.substring(start, e), start, e, kind));
    }

    /** Compiler lexer/section-based completions for a module descriptor. */
    public static List<CompletionItem> completeModule(Source source, int offset) {
        if (source == null || source.text == null) {
            return Collections.emptyList();
        }
        List<CompletionItem> out = new ArrayList<>();
        for (String word : HModuleBlock.completeWords(source.text, offset)) {
            String detail = "module keyword";
            out.add(new CompletionItem(word, word, detail, detail, "keyword"));
        }
        return out;
    }

    private static void addModuleEntry(List<Symbol> out, int next, String sourceName, String parentId,
                                       String name, String kind, String detail, int start, int end) {
        if (start < 0 || end <= start) {
            return;
        }
        int selEnd = Math.min(end, start + Math.max(1, name == null ? 1 : name.length()));
        out.add(new Symbol("m" + next, name == null ? "" : name, kind, detail, sourceName,
                parentId, null, "", start, end, start, selEnd, -1, true));
    }

    public static List<Diagnostic> diagnoseModule(Source source) {
        if (source == null || source.text == null || source.text.isBlank()) {
            return Collections.emptyList();
        }
        try {
            HModuleBlock block = HModuleBlock.parseHeader(source.text);
            if (block == null) {
                String text = source.text;
                int start = 0;
                while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
                    start++;
                }
                int end = Math.min(text.length(), start + 1);
                return List.of(new Diagnostic(source.name, "HL_MODULE",
                        "module descriptor must start with a def module block", start, end, true));
            }
            return Collections.emptyList();
        } catch (HModuleBlock.ParseException ex) {
            return List.of(new Diagnostic(source.name, "HL_MODULE", ex.getMessage(),
                    ex.start, ex.end, true));
        } catch (IllegalArgumentException ex) {
            return List.of(new Diagnostic(source.name, "HL_MODULE", ex.getMessage(), 0,
                    Math.min(1, source.text.length()), true));
        } catch (RuntimeException ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = ex.getClass().getSimpleName();
            }
            return List.of(new Diagnostic(source.name, "HL_MODULE",
                    "module parse failure: " + message, 0,
                    Math.min(1, source.text.length()), true));
        }
    }

    public static Snapshot compile(HadraLanguage language, List<Source> inputSources, String rootId) {
        return compile(language, inputSources, rootId, false);
    }

    public static Snapshot compile(HadraLanguage language, List<Source> inputSources, String rootId,
                                   boolean forceV1) {
        ClassLoader previousLoader = Thread.currentThread().getContextClassLoader();
        ClassLoader compilerLoader = HLSPCompiler.class.getClassLoader();
        String langJar = System.getProperty("hadra.lang.library.jar");
        if (langJar != null && !langJar.trim().isEmpty()) {
            try {
                java.net.URL url = new java.io.File(langJar.trim()).toURI().toURL();
                compilerLoader = new java.net.URLClassLoader(new java.net.URL[]{url}, compilerLoader);
            } catch (java.net.MalformedURLException ignore) {
                // keep the default compiler class loader
            }
        }
        Thread.currentThread().setContextClassLoader(compilerLoader);
        try {
            return compile0(language, inputSources, rootId, forceV1);
        } finally {
            Thread.currentThread().setContextClassLoader(previousLoader);
        }
    }

    private static Snapshot compile0(HadraLanguage language, List<Source> inputSources, String rootId,
                                     boolean forceV1) {
        List<Source> sources = new ArrayList<>();
        Map<String, String> sourceTexts = new LinkedHashMap<>();
        if (inputSources != null) {
            for (Source s : inputSources) {
                if (s == null) {
                    continue;
                }
                sources.add(s);
                sourceTexts.put(s.name, s.text);
            }
        }
        String effectiveRoot = (rootId == null || rootId.trim().isEmpty())
                ? (sources.isEmpty() ? "<memory>" : sources.get(0).name) : rootId;
        SilentHadraContext context = new SilentHadraContext(language);
        HIndexerImpl indexer = new HIndexerImpl(new JIndexStoreMemory());
        HProject project = new HProject(context, indexer);
        project.setRootId(effectiveRoot);
        HL options = new HL(new DefaultHLProjectContext(language, indexer, effectiveRoot));
        options.setProjectRoot(effectiveRoot);
        options.setIncremental(false);
        options.addTask(HTask.RESOLVED_AST);

        List<Diagnostic> diagnostics = new ArrayList<>();
        Map<String, JCompilationUnit> unitsByName = new LinkedHashMap<>();
        Map<String, SourceMapping> mappings = new LinkedHashMap<>();
        List<String> rawTexts = new ArrayList<>();
        for (Source source : sources) {
            rawTexts.add(source.text);
        }
        List<HDialectV1.MappedText> dialectMappings = new ArrayList<>();
        List<String> expandedTexts;
        try {
            expandedTexts = HStage01Parser.preprocessSourceTexts(rawTexts, dialectMappings, forceV1);
        } catch (RuntimeException ex) {
            diagnostics.add(new Diagnostic(null, "X410",
                    "template expansion failed: " + ex.getMessage(), 0, 1, true));
            expandedTexts = new ArrayList<>();
            for (int i = 0; i < rawTexts.size(); i++) {
                HDialectV1.MappedText mapped = i < dialectMappings.size()
                        ? dialectMappings.get(i) : HDialectV1.rewriteWithMap(rawTexts.get(i), forceV1);
                expandedTexts.add(mapped.text);
            }
        }
        for (int i = 0; i < sources.size(); i++) {
            Source source = sources.get(i);
            HDialectV1.MappedText mapped = i < dialectMappings.size()
                    ? dialectMappings.get(i) : HDialectV1.rewriteWithMap(source.text, forceV1);
            mappings.put(source.name, new SourceMapping(source.name, source.text, mapped));
        }
        List<String> compiledTexts = new ArrayList<>();
        try {
            compiledTexts.addAll(expandedTexts);
            HConstructRegistry.setCurrent(HConstructRegistry.scan(compiledTexts));
            for (int i = 0; i < sources.size(); i++) {
                Source source = sources.get(i);
                String compiledText = i < compiledTexts.size()
                        ? compiledTexts.get(i) : mappings.get(source.name).dialectText;
                DefaultJCompilationUnit unit = new DefaultJCompilationUnit(
                        JTextSourceFactory.fromString(compiledText, source.name), context);
                if (unit.getAst() instanceof HNBlock.CompilationUnitBlock) {
                    ((HNBlock.CompilationUnitBlock) unit.getAst()).setCompilationUnit(unit);
                }
                project.addCompilationUnit(unit);
                unitsByName.put(source.name, unit);
            }
            ((HLJTypes) context.types()).setIndexer(indexer);
            if (project.isSuccessful()) {
                new HStage02Preprocessor().processProject(project, options);
            }
            if (project.isSuccessful()) {
                new HStage03Indexer(false).processProject(project, options);
            }
            if (project.isSuccessful()) {
                new HStage04DefinitionResolver(false).processProject(project, options);
            }
            if (project.isSuccessful()) {
                new HStage05CallResolver(false).processProject(project, options);
            }
        } catch (Throwable error) {
            String message = error.getMessage();
            if (message == null || message.isEmpty()) {
                message = error.getClass().getName();
            }
            diagnostics.add(new Diagnostic(null, "HL_INTERNAL", "compiler failure: " + message,
                    0, 1, true));
        }

        try {
            for (JSourceMessage message : project.log()) {
                int level = message == null || message.getLevel() == null
                        ? java.util.logging.Level.INFO.intValue() : message.getLevel().intValue();
                if (level < java.util.logging.Level.WARNING.intValue()) {
                    continue;
                }
                boolean error = level >= java.util.logging.Level.SEVERE.intValue();
                JTextSourceToken token = message.getToken();
                String srcName = token != null && token.getSource() != null
                        ? token.getSource().name() : null;
                int rawStart = token == null ? 0 : (int) Math.max(0, token.getStartCharacterNumber());
                int rawEnd = token == null ? rawStart : (int) Math.max(rawStart, token.getEndCharacterNumber());
                SourceMapping mapping = srcName == null ? null : mappings.get(srcName);
                int start = mapping == null ? rawStart : mapping.toOriginal(rawStart);
                int end = mapping == null ? rawEnd : mapping.toOriginal(rawEnd);
                if (end <= start) {
                    int limit = mapping == null ? Integer.MAX_VALUE : mapping.originalText.length();
                    end = Math.min(limit, start + 1);
                }
                String code = message.getId();
                if (code == null || code.isEmpty()) {
                    code = error ? "HL_ERROR" : "HL_WARNING";
                }
                diagnostics.add(new Diagnostic(srcName, code, safeText(message), start, end, error));
            }
        } catch (Throwable error) {
            diagnostics.add(new Diagnostic(null, "HL_INTERNAL",
                    "unable to read compiler log: " + error, 0, 1, true));
        }

        ModelBuilder builder = new ModelBuilder(language, indexer, effectiveRoot,
                sources, sourceTexts, unitsByName, diagnostics, mappings);
        builder.build();
        return builder.snapshot();
    }

    private static String safeText(JSourceMessage message) {
        try {
            if (message.getMessage() != null) {
                String t = message.getMessage().getText();
                if (t != null && !t.trim().isEmpty()) {
                    return t.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            String t = message.toString(false);
            if (t != null && !t.trim().isEmpty()) {
                return t.trim();
            }
        } catch (Throwable ignored) {
        }
        return "HadraLang diagnostic";
    }

    private static final class SilentLog extends DefaultJCompilerLog {
        @Override
        public void printlnMessage(JSourceMessage jSourceMessage) {
        }

        @Override
        public void printFooter() {
        }
    }

    private static final class SilentHadraContext extends HadraContextImpl {
        SilentHadraContext(JContext parent) {
            super(parent);
            log(new SilentLog());
        }

        @Override
        public HadraContext newContext() {
            return new SilentHadraContext(this);
        }
    }

    private static final class Ctx {
        Symbol typeSymbol;
        Symbol methodSymbol;
        boolean inMethod;
        String ownerType;
        final Map<String, Symbol> typeVariables = new LinkedHashMap<>();

        Ctx() {
        }

        Ctx(Ctx parent) {
            this.typeSymbol = parent.typeSymbol;
            this.methodSymbol = parent.methodSymbol;
            this.inMethod = parent.inMethod;
            this.ownerType = parent.ownerType;
            this.typeVariables.putAll(parent.typeVariables);
        }
    }

    private static final class ModelBuilder {
        final HadraLanguage language;
        final HIndexerImpl indexer;
        final String rootId;
        final List<Source> sources;
        final Map<String, String> sourceTexts;
        final Map<String, JCompilationUnit> unitsByName;
        final List<Diagnostic> diagnostics;
        final Map<String, SourceMapping> mappings;
        final List<Symbol> symbols = new ArrayList<>();
        final Map<String, Symbol> symbolsById = new LinkedHashMap<>();
        final List<Occurrence> occurrences = new ArrayList<>();
        final Map<String, List<Symbol>> symbolsByDeclKey = new LinkedHashMap<>();
        final Map<String, Symbol> typeByFullName = new LinkedHashMap<>();
        final Map<String, Symbol> typeBySimpleName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> methodsByOwnerName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> methodsByName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> fieldsByOwnerName = new LinkedHashMap<>();
        final Map<String, Symbol> externalSymbolsByKey = new LinkedHashMap<>();
        int nextId = 0;

        ModelBuilder(HadraLanguage language, HIndexerImpl indexer, String rootId,
                     List<Source> sources, Map<String, String> sourceTexts,
                     Map<String, JCompilationUnit> unitsByName, List<Diagnostic> diagnostics,
                     Map<String, SourceMapping> mappings) {
            this.language = language;
            this.indexer = indexer;
            this.rootId = rootId;
            this.sources = sources;
            this.sourceTexts = sourceTexts;
            this.unitsByName = unitsByName;
            this.diagnostics = diagnostics;
            this.mappings = mappings;
        }

        Snapshot snapshot() {
            deduplicateOccurrences();
            return new Snapshot(sources, sourceTexts, unitsByName, diagnostics,
                    symbols, symbolsById, occurrences, symbolsByDeclKey,
                    language, indexer, rootId, mappings);
        }

        void deduplicateOccurrences() {
            Map<String, Occurrence> unique = new LinkedHashMap<>();
            for (Occurrence o : occurrences) {
                String key = o.sourceName + ":" + o.start + ":" + o.end + ":" + o.declarationId;
                Occurrence existing = unique.get(key);
                if (existing == null || (o.declaration && !existing.declaration)) {
                    unique.put(key, o);
                }
            }
            occurrences.clear();
            occurrences.addAll(unique.values());
        }

        void build() {
            for (Source source : sources) {
                JCompilationUnit unit = unitsByName.get(source.name);
                if (unit == null || unit.getAst() == null) {
                    continue;
                }
                visit(unit.getAst(), source.name, new Ctx());
            }
            linkExternalsToProject();
        }

        /**
         * Sources are visited one after the other, so a use in one file can be seen before the
         * declaration in a later file exists; it then resolves to an external symbol. Once every
         * declaration is known, such uses are re-pointed at the project declaration (same owner type,
         * name and arity; instance methods count the receiver as first argument). Ambiguous matches
         * (overloads of equal arity) are left external. Constructors stay as they are.
         */
        void linkExternalsToProject() {
            Map<String, String> remap = new LinkedHashMap<>();
            for (Symbol ext : symbols) {
                if (ext.sourceName != null || ext.ownerType == null) {
                    continue;
                }
                Symbol found = null;
                int matches = 0;
                for (Symbol d : symbols) {
                    if (d.sourceName == null || !ext.ownerType.equals(d.ownerType) || !d.name.equals(ext.name)) {
                        continue;
                    }
                    boolean same;
                    switch (ext.kind) {
                        case "method":
                            same = "method".equals(d.kind) && d.arity == ext.arity - 1;
                            break;
                        case "function":
                            same = ("method".equals(d.kind) || "function".equals(d.kind)) && d.arity == ext.arity;
                            break;
                        case "field":
                        case "enumMember":
                            same = d.kind.equals(ext.kind);
                            break;
                        case "class":
                        case "interface":
                        case "enum":
                        case "struct":
                            same = d.parentId == null && ("class".equals(d.kind) || "interface".equals(d.kind)
                                    || "enum".equals(d.kind) || "struct".equals(d.kind));
                            break;
                        default:
                            same = false;
                    }
                    if (same) {
                        found = d;
                        matches++;
                    }
                }
                if (matches == 1) {
                    remap.put(ext.id, found.id);
                }
            }
            if (remap.isEmpty()) {
                return;
            }
            for (int i = 0; i < occurrences.size(); i++) {
                Occurrence o = occurrences.get(i);
                String to = remap.get(o.declarationId);
                if (to != null) {
                    occurrences.set(i, new Occurrence(o.sourceName, o.start, o.end, to, o.declaration));
                }
            }
        }

        void visit(JNode node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            if (node instanceof HNAnnotationCall) {
                visitAnnotationCall((HNAnnotationCall) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNode) {
                visitAnnotations((HNode) node, sourceName, ctx);
            }
            if (node instanceof HNThrow) {
                visitThrow((HNThrow) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNDeclareType) {
                declareType((HNDeclareType) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNDeclareInvokable) {
                declareInvokable((HNDeclareInvokable) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNDeclareIdentifier) {
                declareIdentifier((HNDeclareIdentifier) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNBlock) {
                for (JNode st : ((HNBlock) node).getStatements()) {
                    visit(st, sourceName, ctx);
                }
                return;
            }
            if (node instanceof HNDeclareMetaPackage) {
                visitMetaPackage((HNDeclareMetaPackage) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNImport) {
                visitImport((HNImport) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNMetaPackageId
                    || node instanceof HNMetaPackageGroup || node instanceof HNMetaPackageArtifact
                    || node instanceof HNMetaPackageVersion) {
                return;
            }
            if (node instanceof HNTypeToken) {
                visitTypeToken((HNTypeToken) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNExtends) {
                visitExtends((HNExtends) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNIdentifier) {
                visitIdentifier((HNIdentifier) node, sourceName, ctx);
                return;
            }
            if (node instanceof HNDeclareTokenIdentifier) {
                HNDeclareTokenIdentifier ti = (HNDeclareTokenIdentifier) node;
                declareTokenVariable(ti, sourceName, ctx, null, "variable", ctx.inMethod);
                return;
            }
            if (node instanceof HNDeclareTokenList || node instanceof HNDeclareTokenTuple) {
                if (node instanceof HNDeclareTokenList) {
                    for (HNDeclareTokenIdentifier ti : ((HNDeclareTokenList) node).getItems()) {
                        visit(ti, sourceName, ctx);
                    }
                } else {
                    for (HNDeclareTokenTupleItem ti : ((HNDeclareTokenTuple) node).getItems()) {
                        if (ti != null) {
                            visit(ti, sourceName, ctx);
                        }
                    }
                }
                return;
            }
            List<JNode> children = node.getChildrenNodes();
            if (children != null) {
                for (JNode child : children) {
                    visit(child, sourceName, ctx);
                }
            }
        }

        void declareType(HNDeclareType node, String sourceName, Ctx ctx) {
            JToken nameToken = node.getNameToken();
            if (nameToken == null) {
                return;
            }
            if (isGeneratedToken(sourceName, nameToken)) {
                return;
            }
            String kind = typeKind(node);
            String name = node.getName();
            int selStart = tokenStart(sourceName, nameToken, 0);
            int selEnd = tokenEnd(sourceName, nameToken, selStart + name.length());
            int start = tokenStart(sourceName, node.getStartToken(), selStart);
            int end = tokenEnd(sourceName, node.getEndToken(), selEnd);
            String owner = ctx.typeSymbol != null ? ctx.typeSymbol.ownerType : null;
            if (owner == null && node.getFullName() != null) {
                owner = node.getFullName();
            } else if (owner == null) {
                owner = name;
            }
            Symbol sym = addSymbol(name, kind, "type " + kind + " " + name, sourceName,
                    ctx.typeSymbol == null ? null : ctx.typeSymbol.id,
                    owner, "", start, end, selStart, selEnd, -1, true);
            if (node.getFullName() != null && !node.getFullName().isEmpty()) {
                typeByFullName.putIfAbsent(node.getFullName(), sym);
            }
            typeBySimpleName.putIfAbsent(name, sym);
            addDeclaration(sym, sourceName, nameToken);
            Ctx child = new Ctx(ctx);
            child.typeSymbol = sym;
            child.inMethod = false;
            child.ownerType = node.getFullName();
            declareTypeParameters(node.getGenericVariables(), sourceName, sym, child);
            if (node.getExtends() != null) {
                for (HNExtends ex : node.getExtends()) {
                    visit(ex, sourceName, child);
                }
            }
            if (node.getMainConstructorArgs() != null) {
                for (HNDeclareIdentifier arg : node.getMainConstructorArgs()) {
                    declareIdentifier(arg, sourceName, child);
                }
            }
            if (node.getBody() != null) {
                visit(node.getBody(), sourceName, child);
            }
        }

        String typeKind(HNDeclareType node) {
            if (HNAnnotationList.isModifier("enum", node.getAnnotations())) {
                return "enum";
            }
            if (HNAnnotationList.isModifier("interface", node.getAnnotations())) {
                return "interface";
            }
            if (HNAnnotationList.isModifier("struct", node.getAnnotations())) {
                return "struct";
            }
            if (HNAnnotationList.isModifier("record", node.getAnnotations())) {
                return "struct";
            }
            String token = node.getStartToken() == null ? null : node.getStartToken().image;
            if (token != null) {
                if (token.equals("interface") || token.equals("enum") || token.equals("struct")
                        || token.equals("record") || token.equals("class")) {
                    return token.equals("record") ? "struct" : token;
                }
            }
            return "class";
        }

        void declareInvokable(HNDeclareInvokable node, String sourceName, Ctx ctx) {
            JToken nameToken = node.getNameToken();
            if (nameToken == null) {
                return;
            }
            if (isGeneratedToken(sourceName, nameToken)) {
                return;
            }
            String name = node.getName();
            if (isSyntheticToken(name, nameToken)
                    || hasOtherDeclarationAt(sourceName, nameToken, name)) {
                return;
            }
            boolean ctor = node.isConstr() || "constructor".equals(name) || "init".equals(name)
                    || (ctx.typeSymbol != null && ctx.typeSymbol.name.equals(name) && node.getReturnTypeName() == null);
            String kind = ctor ? "constructor" : (ctx.typeSymbol != null ? "method" : "function");
            List<String> paramTypes = new ArrayList<>();
            StringBuilder params = new StringBuilder();
            for (HNDeclareIdentifier arg : node.getArguments()) {
                if (params.length() > 0) {
                    params.append(", ");
                }
                HNTypeToken tt = arg.getIdentifierTypeNode();
                String tn = tt == null ? "" : String.valueOf(tt);
                if (!tn.isEmpty()) {
                    params.append(tn).append(' ');
                }
                params.append(arg.getIdentifierName());
                paramTypes.add(tn);
            }
            String ret = node.getReturnTypeName() == null ? "" : String.valueOf(node.getReturnTypeName());
            int selStart = tokenStart(sourceName, nameToken, 0);
            int selEnd = tokenEnd(sourceName, nameToken, selStart + name.length());
            int start = tokenStart(sourceName, node.getStartToken(), selStart);
            int end = tokenEnd(sourceName, node.getEndToken(), start);
            String owner = ctx.typeSymbol == null ? null : ctx.typeSymbol.ownerType;
            Symbol sym = addSymbol(name, kind, kind + " " + name + "(" + params + ")",
                    sourceName, ctx.typeSymbol == null ? null : ctx.typeSymbol.id,
                    owner, ret, start, end, selStart, selEnd, node.getArguments().size(), true);
            addDeclaration(sym, sourceName, nameToken);
            if (ctx.typeSymbol != null) {
                methodsByOwnerName.computeIfAbsent(ctx.typeSymbol.name + "|" + name, k -> new ArrayList<>()).add(sym);
                if (ctx.typeSymbol.ownerType != null) {
                    methodsByOwnerName.computeIfAbsent(ctx.typeSymbol.ownerType + "|" + name, k -> new ArrayList<>()).add(sym);
                }
            }
            methodsByName.computeIfAbsent(name, k -> new ArrayList<>()).add(sym);

            Ctx child = new Ctx(ctx);
            child.methodSymbol = sym;
            child.inMethod = true;
            declareTypeParameters(node.getGenericVariables(), sourceName, sym, child);
            for (HNDeclareIdentifier arg : node.getArguments()) {
                HNDeclareTokenIdentifier[] tokens = HNodeUtils.flatten(arg.getIdentifierToken());
                for (HNDeclareTokenIdentifier tokenNode : tokens) {
                    JToken tok = tokenNode.getToken();
                    if (tok == null || isGeneratedToken(sourceName, tok)
                            || isSyntheticToken(tokenNode.getName(), tok)) {
                        continue;
                    }
                    if (hasOtherDeclarationAt(sourceName, tok, tokenNode.getName())) {
                        continue;
                    }
                    int ps = tokenStart(sourceName, tok, 0);
                    int pe = tokenEnd(sourceName, tok, ps + tokenNode.getName().length());
                    Symbol param = addSymbol(tokenNode.getName(), "parameter",
                            "parameter " + arg.getIdentifierName(), sourceName,
                            sym.id, owner, "", ps, pe, ps, pe, -1, false);
                    addDeclaration(param, sourceName, tok);
                }
                if (arg.getIdentifierTypeNode() != null) {
                    visitTypeToken(arg.getIdentifierTypeNode(), sourceName, child);
                }
            }
            if (node.getReturnTypeName() != null) {
                visitTypeToken(node.getReturnTypeName(), sourceName, child);
            }
            if (node.getBody() != null) {
                visit(node.getBody(), sourceName, child);
            }
        }

        void declareTypeParameters(HNTypeToken[] variables, String sourceName, Symbol parent, Ctx target) {
            if (variables == null) {
                return;
            }
            for (HNTypeToken variable : variables) {
                if (variable == null) {
                    continue;
                }
                JToken token = variable.getNameToken();
                if (token == null || isGeneratedToken(sourceName, token)) {
                    continue;
                }
                String name = variable.getTypenameOrVar() == null ? null : variable.getTypenameOrVar().name();
                if (name == null || name.isEmpty()) {
                    name = token.image;
                }
                if (name == null || name.isEmpty() || isSyntheticToken(name, token)
                        || hasOtherDeclarationAt(sourceName, token, name)) {
                    continue;
                }
                int start = tokenStart(sourceName, token, 0);
                int end = tokenEnd(sourceName, token, start + name.length());
                Symbol sym = addSymbol(name, "typeParameter", "typeParameter " + name, sourceName,
                        parent == null ? null : parent.id,
                        parent == null ? target.ownerType : parent.ownerType,
                        "", start, end, start, end, -1, false);
                addDeclaration(sym, sourceName, token);
                target.typeVariables.put(name, sym);
                if (variable.vars() != null) {
                    for (HNTypeToken bound : variable.vars()) {
                        visitTypeToken(bound, sourceName, target);
                    }
                }
                if (variable.getUpperBounds() != null) {
                    for (HNTypeToken bound : variable.getUpperBounds()) {
                        visitTypeToken(bound, sourceName, target);
                    }
                }
                if (variable.getLowerBounds() != null) {
                    for (HNTypeToken bound : variable.getLowerBounds()) {
                        visitTypeToken(bound, sourceName, target);
                    }
                }
            }
        }

        void declareIdentifier(HNDeclareIdentifier node, String sourceName, Ctx ctx) {
            String kind;
            boolean outline;
            if (ctx.inMethod) {
                kind = "variable";
                outline = false;
            } else if (ctx.typeSymbol != null) {
                kind = isEnumConstant(node, ctx) ? "enumMember" : "field";
                outline = true;
            } else {
                kind = "variable";
                outline = true;
            }
            String typeName = node.getIdentifierTypeNode() == null ? "" : String.valueOf(node.getIdentifierTypeNode());
            // `val x = expr`: no written type, but the front end inferred one (result type, not shown in the detail)
            String resultType = typeName;
            if (resultType.isEmpty()) {
                try {
                    JType inferred = node.getEffectiveIdentifierType();
                    resultType = inferred == null || "var".equals(inferred.getName()) ? "" : inferred.getName();
                } catch (Throwable ignored) {
                    resultType = "";
                }
            }
            HNDeclareTokenIdentifier[] tokens = HNodeUtils.flatten(node.getIdentifierToken());
            for (HNDeclareTokenIdentifier tokenNode : tokens) {
                JToken tok = tokenNode.getToken();
                if (tok == null) {
                    continue;
                }
                if (isGeneratedToken(sourceName, tok)) {
                    continue;
                }
                String name = tokenNode.getName();
                if (isSyntheticToken(name, tok)
                        || hasOtherDeclarationAt(sourceName, tok, name)) {
                    continue;
                }
                int start = tokenStart(sourceName, tok, 0);
                int end = tokenEnd(sourceName, tok, start + name.length());
                String owner = ctx.typeSymbol == null ? null : ctx.typeSymbol.ownerType;
                Symbol sym = addSymbol(name, kind,
                        (typeName.isEmpty() ? "" : typeName + " ") + name,
                        sourceName,
                        ctx.typeSymbol != null && !ctx.inMethod ? ctx.typeSymbol.id
                                : (ctx.methodSymbol != null && !outline ? ctx.methodSymbol.id : null),
                        owner, resultType, start, end, start, end, -1, outline);
                addDeclaration(sym, sourceName, tok);
                if (ctx.typeSymbol != null
                        && ("field".equals(kind) || "enumMember".equals(kind))) {
                    fieldsByOwnerName.computeIfAbsent(ctx.typeSymbol.name + "|" + name,
                            k -> new ArrayList<>()).add(sym);
                }
            }
            Ctx child = new Ctx(ctx);
            if (node.getIdentifierTypeNode() != null) {
                visitTypeToken(node.getIdentifierTypeNode(), sourceName, child);
            }
            if (node.getInitValue() != null) {
                visit(node.getInitValue(), sourceName, child);
            }
            if (node.getInitializerStatement() != null && node.getInitializerStatement() != node.getInitValue()) {
                visit(node.getInitializerStatement(), sourceName, child);
            }
        }

        boolean isEnumConstant(HNDeclareIdentifier node, Ctx ctx) {
            if (ctx.typeSymbol == null || !"enum".equals(ctx.typeSymbol.kind)
                    || node.getAnnotations() == null) {
                return false;
            }
            for (HNAnnotationCall annotation : node.getAnnotations()) {
                if ("enumconstant".equals(annotationName(annotation))) {
                    return true;
                }
            }
            return false;
        }

        String annotationName(HNAnnotationCall annotation) {
            if (annotation == null || annotation.getName() == null) {
                return null;
            }
            HNode name = annotation.getName();
            if (name instanceof HNTypeToken) {
                JTypeNameOrVariable variable = ((HNTypeToken) name).getTypenameOrVar();
                if (variable != null && variable.name() != null) {
                    return variable.name();
                }
            }
            JToken token = name.getStartToken();
            return token == null ? null : token.image;
        }

        void declareTokenVariable(HNDeclareTokenIdentifier tokenNode, String sourceName, Ctx ctx,
                                  String parentId, String kind, boolean inMethod) {
            JToken tok = tokenNode.getToken();
            if (tok == null || isGeneratedToken(sourceName, tok)) {
                return;
            }
            String name = tokenNode.getName();
            if (isSyntheticToken(name, tok)
                    || hasOtherDeclarationAt(sourceName, tok, name)) {
                return;
            }
            int start = tokenStart(sourceName, tok, 0);
            int end = tokenEnd(sourceName, tok, start + name.length());
            Symbol sym = addSymbol(name, kind, kind + " " + name, sourceName,
                    parentId, ctx.typeSymbol == null ? null : ctx.typeSymbol.ownerType,
                    "", start, end, start, end, -1, false);
            addDeclaration(sym, sourceName, tok);
        }

        Symbol addSymbol(String name, String kind, String detail, String sourceName, String parentId,
                         String owner, String returnType, int start, int end,
                         int selectionStart, int selectionEnd, int arity, boolean outline) {
            String id = "s" + (++nextId);
            Symbol sym = new Symbol(id, name, kind, detail, sourceName, parentId, owner, returnType,
                    start, end, selectionStart, selectionEnd, arity, outline);
            symbols.add(sym);
            symbolsById.put(id, sym);
            return sym;
        }

        void addDeclaration(Symbol sym, String sourceName, JToken token) {
            int start = tokenStart(sourceName, token, sym.selectionStart);
            int end = tokenEnd(sourceName, token, sym.selectionEnd);
            Occurrence occ = new Occurrence(sourceName, start, end, sym.id, true);
            occurrences.add(occ);
            symbolsByDeclKey.computeIfAbsent(sourceName + ":" + start, k -> new ArrayList<>()).add(sym);
        }

        void visitThrow(HNThrow node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            JToken token = node.getStartToken();
            if (token != null && !isGeneratedToken(sourceName, token)) {
                String keyword = node.isYield() ? "yield" : "throw";
                if (token.image != null && !token.image.isEmpty()) {
                    keyword = token.image;
                }
                Symbol target = external("keyword|" + keyword, keyword, "keyword",
                        "keyword " + keyword, null, "", -1);
                if (target != null) {
                    int start = tokenStart(sourceName, token, 0);
                    int end = tokenEnd(sourceName, token, start + keyword.length());
                    occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
                }
            }
            if (node.getExceptionInstance() != null) {
                visit(node.getExceptionInstance(), sourceName, ctx);
            }
        }

        void visitAnnotations(HNode node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            HNAnnotationCall[] annotations = null;
            try {
                annotations = node.getAnnotations();
            } catch (Throwable ignored) {
                annotations = null;
            }
            if (annotations != null) {
                for (HNAnnotationCall annotation : annotations) {
                    visitAnnotationCall(annotation, sourceName, ctx);
                }
            }
        }

        void visitAnnotationCall(HNAnnotationCall annotation, String sourceName, Ctx ctx) {
            if (annotation == null) {
                return;
            }
            HNode nameNode = annotation.getName();
            JToken startToken = nameNode == null ? null : nameNode.getStartToken();
            JToken endToken = nameNode == null ? null : nameNode.getEndToken();
            String annotationName = annotationName(annotation);
            if (startToken != null && !isGeneratedToken(sourceName, startToken)
                    && !"enumconstant".equals(annotationName)
                    && !"enumsynthetic".equals(annotationName)
                    && !"ctorparam".equals(annotationName)) {
                String name = annotationName == null || annotationName.isEmpty()
                        ? startToken.image : annotationName;
                if (name != null && !name.isEmpty()) {
                    Symbol target = external("decorator|" + name, name, "decorator",
                            "annotation @" + name, null, "", -1);
                    if (target != null) {
                        int start = tokenStart(sourceName, startToken, 0);
                        int end = tokenEnd(sourceName, endToken,
                                start + Math.max(1, name.length()));
                        String originalText = sourceTexts.get(sourceName);
                        boolean mapped = originalText == null
                                || (start >= 0 && end <= originalText.length()
                                && originalText.substring(start, end).equals(startToken.image));
                        if (mapped) {
                            occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
                        }
                    }
                }
            }
            if (annotation.getArgs() != null) {
                for (HNode arg : annotation.getArgs()) {
                    visit(arg, sourceName, ctx);
                }
            }
        }

        void visitTypeToken(HNTypeToken node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            JType type = node.getTypeVal();
            String full = type == null ? null : type.getName();
            JToken nameToken = node.getNameToken();
            if (full != null && nameToken != null && !isGeneratedToken(sourceName, nameToken)) {
                Symbol target = findType(full);
                if (target == null && ctx != null) {
                    target = ctx.typeVariables.get(full);
                    if (target == null && type instanceof JTypeVariable) {
                        target = ctx.typeVariables.get(((JTypeVariable) type).getVName());
                    }
                    if (target == null && nameToken.image != null) {
                        target = ctx.typeVariables.get(nameToken.image);
                    }
                }
                if (target == null && type != null) {
                    target = externalTypeSymbol(type);
                }
                if (target != null) {
                    int start = tokenStart(sourceName, nameToken, 0);
                    int end = tokenEnd(sourceName, nameToken, start + String.valueOf(node).length());
                    occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
                }
            }
            // nested generic type arguments and bounds
            if (node.vars() != null) {
                for (HNTypeToken arg : node.vars()) {
                    visitTypeToken(arg, sourceName, ctx);
                }
            }
            if (node.getLowerBounds() != null) {
                for (HNTypeToken arg : node.getLowerBounds()) {
                    visitTypeToken(arg, sourceName, ctx);
                }
            }
            if (node.getUpperBounds() != null) {
                for (HNTypeToken arg : node.getUpperBounds()) {
                    visitTypeToken(arg, sourceName, ctx);
                }
            }
        }

        void visitMetaPackage(HNDeclareMetaPackage node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            HNMetaPackageId moduleId = node.getModuleId();
            HNode nameNode = null;
            String packageName = null;
            if (moduleId != null) {
                HNMetaPackageGroup group = moduleId.getGroup();
                if (group != null && group.getStartToken() != null) {
                    nameNode = group;
                    packageName = String.valueOf(group);
                } else {
                    nameNode = moduleId;
                    packageName = String.valueOf(moduleId);
                }
            }
            if (packageName != null && !packageName.isEmpty() && nameNode != null) {
                JToken startToken = nameNode.getStartToken();
                JToken endToken = nameNode.getEndToken();
                if (startToken != null && !isGeneratedToken(sourceName, startToken)) {
                    int start = tokenStart(sourceName, startToken, 0);
                    int end = tokenEnd(sourceName, endToken, start + packageName.length());
                    String original = sourceTexts.get(sourceName);
                    boolean matches = original == null
                            || (start >= 0 && end <= original.length()
                            && original.substring(start, end).equals(packageName));
                    if (matches) {
                        Symbol target = external("package|" + packageName, packageName,
                                "package", "package " + packageName, null, "", -1);
                        if (target != null) {
                            occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
                        }
                    }
                }
            }
            if (node.getBody() != null) {
                visit(node.getBody(), sourceName, ctx);
            }
        }

        void visitImport(HNImport node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            String value = node.getValue();
            if (value == null || value.isEmpty() || value.indexOf(':') >= 0) {
                return;
            }
            if (value.endsWith(".*")) {
                String packageName = value.substring(0, value.length() - 2);
                if (packageName.isEmpty()) {
                    return;
                }
                Symbol target = external("package|" + packageName, packageName,
                        "package", "import package " + packageName + ".*", null, "", -1);
                if (target == null) {
                    return;
                }
                JToken startToken = node.getStartToken();
                JToken endToken = node.getEndToken();
                if (startToken == null) {
                    return;
                }
                int from = tokenStart(sourceName, startToken, 0);
                int to = tokenEnd(sourceName, endToken, from);
                String original = sourceTexts.get(sourceName);
                int start = -1;
                if (original != null && from >= 0 && to <= original.length()) {
                    int found = original.indexOf(packageName, from);
                    if (found >= 0 && found + packageName.length() <= to) {
                        start = found;
                    }
                }
                if (start >= 0) {
                    occurrences.add(new Occurrence(sourceName, start,
                            start + packageName.length(), target.id, false));
                }
                return;
            }
            int dot = value.lastIndexOf('.');
            String simple = dot >= 0 ? value.substring(dot + 1) : value;
            if (simple.isEmpty()) {
                return;
            }
            Symbol target = findType(value);
            if (target == null) {
                try {
                    JType importedType = language.types().forName(value);
                    target = externalTypeSymbol(importedType);
                } catch (Throwable ignored) {
                    target = null;
                }
            }
            if (target == null) {
                return;
            }
            JToken startToken = node.getStartToken();
            JToken endToken = node.getEndToken();
            if (startToken == null) {
                return;
            }
            int from = tokenStart(sourceName, startToken, 0);
            int to = tokenEnd(sourceName, endToken, from);
            String original = sourceTexts.get(sourceName);
            int start = -1;
            if (original != null && from >= 0 && to <= original.length() && to > from) {
                int found = original.lastIndexOf(simple, to - simple.length());
                if (found >= from && found + simple.length() <= to) {
                    start = found;
                }
            }
            if (start < 0) {
                start = tokenStart(sourceName, endToken, from);
            }
            if (start < 0 || start >= (original == null ? Integer.MAX_VALUE : original.length())
                    || isGeneratedToken(sourceName, startToken)) {
                return;
            }
            occurrences.add(new Occurrence(sourceName, start, start + simple.length(),
                    target.id, false));
        }

        void visitExtends(HNExtends node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            Symbol target = resolveElement(node.getElement(), sourceName);
            if (target == null) {
                target = externalSymbol(node.getElement());
            }
            if (target == null && node.getFullName() != null) {
                target = findType(node.getFullName());
                if (target == null) {
                    target = findType(node.getName());
                }
            }
            JToken token = node.getStartToken();
            if (target != null && token != null && !isGeneratedToken(sourceName, token)
                    && !isSyntheticToken(node.getName(), token)) {
                int start = tokenStart(sourceName, token, 0);
                String name = node.getName();
                int length = name == null || name.isEmpty() ? token.image.length() : name.length();
                int end = tokenEnd(sourceName, token, start + length);
                occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
            }
            List<JNode> children = node.getChildrenNodes();
            if (children != null) {
                for (JNode child : children) {
                    visit(child, sourceName, ctx);
                }
            }
        }

        void visitIdentifier(HNIdentifier node, String sourceName, Ctx ctx) {
            JToken token = node.getNameToken();
            if (token == null) {
                return;
            }
            if (isGeneratedToken(sourceName, token)) {
                return;
            }
            Symbol target = resolveElement(node.getElement(), sourceName);
            if (target == null) {
                target = externalSymbol(node.getElement());
            }
            if (target == null) {
                return;
            }
            int start = tokenStart(sourceName, token, 0);
            int end = tokenEnd(sourceName, token, start + token.image.length());
            occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
        }

        /**
         * Declarations behind a resolved element that live outside the project
         * sources (JDK/Nuts library types, methods, constructors and fields).
         * They have no local declaration location, but still drive hover,
         * semantic tokens and in-project references.
         */
        Symbol externalSymbol(HNElement element) {
            if (element == null) {
                return null;
            }
            if (element instanceof HNElementType || element instanceof HNElementIdentifierDef) {
                JType type = element instanceof HNElementType
                        ? ((HNElementType) element).getValue()
                        : ((HNElementIdentifierDef) element).getValue();
                return type == null ? null : externalTypeSymbol(type);
            }
            if (element instanceof HNElementMethod) {
                HNElementMethod e = (HNElementMethod) element;
                JInvokable inv = e.getInvokable();
                if (inv == null) {
                    return null;
                }
                JType declaring = e.getDeclaringType();
                if (declaring == null && inv instanceof JMethod) {
                    declaring = ((JMethod) inv).getDeclaringType();
                }
                JSignature sig = inv.getSignature();
                if (declaring == null && inv instanceof JMethod && !((JMethod) inv).isStatic()
                        && sig != null && sig.argTypes() != null && sig.argTypes().length > 0) {
                    declaring = sig.argTypes()[0];
                }
                String owner = declaring == null ? null : declaring.getName();
                String signature = signatureText(inv, inv.getName());
                String ret = inv.getReturnType() == null ? "" : inv.getReturnType().getName();
                String kind = inv instanceof JMethod && ((JMethod) inv).isStatic() ? "function" : "method";
                String detail = kind + " " + signature
                        + (ret.isEmpty() || "void".equals(ret) ? "" : " : " + ret);
                String key = "inv|" + owner + "|" + signature + "|" + ret;
                return external(key, inv.getName(), kind, detail, owner, ret,
                        sig == null ? -1 : sig.argTypes().length);
            }
            if (element instanceof HNElementConstructor) {
                HNElementConstructor e = (HNElementConstructor) element;
                JInvokable inv = e.getInvokable();
                JType declaring = e.getDeclaringType();
                if (declaring == null && inv instanceof JConstructor) {
                    declaring = ((JConstructor) inv).getDeclaringType();
                }
                String owner = declaring == null ? null : declaring.getName();
                String name = declaring != null && declaring.getSimpleName() != null
                        && !declaring.getSimpleName().isEmpty()
                        ? declaring.getSimpleName()
                        : (inv == null ? (owner == null ? "?" : owner) : inv.getName());
                String signature = inv == null ? owner + "()" : signatureText(inv, name);
                String detail = "constructor " + signature;
                String key = "ctor|" + owner + "|" + signature;
                return external(key, name, "constructor", detail, owner, "",
                        inv == null || inv.getSignature() == null
                                ? -1 : inv.getSignature().argTypes().length);
            }
            if (element instanceof HNElementField) {
                HNElementField e = (HNElementField) element;
                String owner = e.getDeclaringType() == null ? null : e.getDeclaringType().getName();
                String name = e.getName();
                if (name == null && e.getField() != null) {
                    name = e.getField().name();
                }
                if (name == null || name.isEmpty()) {
                    return null;
                }
                JType fieldType = e.getField() != null && e.getField().type() != null
                        ? e.getField().type() : e.getEffectiveType();
                String typeName = fieldType == null ? "" : fieldType.getName();
                String detail = (typeName.isEmpty() ? "" : typeName + " ") + name;
                String key = "field|" + owner + "|" + name + "|" + typeName;
                return external(key, name, "field", detail, owner, typeName, -1);
            }
            return null;
        }

        Symbol externalTypeSymbol(JType type) {
            if (type == null || type instanceof JTypeVariable) {
                return null;
            }
            String full = type.getName();
            if (full == null || full.isEmpty()) {
                return null;
            }
            boolean primitive = type.isPrimitive() || "void".equals(full);
            JType raw = type.getRawType();
            String rawFull = raw == null || raw.getName() == null ? stripTypeArguments(full) : raw.getName();
            String kind;
            if (primitive) {
                kind = "type";
            } else if (type.isInterface()) {
                kind = "interface";
            } else if (type.getKind() == JTypeKind.ENUM) {
                kind = "enum";
            } else {
                kind = "class";
            }
            String simple = primitive ? rawFull : (raw == null ? null : raw.getSimpleName());
            if (simple == null || simple.isEmpty() || simple.indexOf('<') >= 0) {
                simple = rawFull;
                int dot = simple.lastIndexOf('.');
                if (dot >= 0) {
                    simple = simple.substring(dot + 1);
                }
            }
            String detail = primitive ? "type " + full : "type " + kind + " " + full;
            return external("type|" + kind + "|" + rawFull, simple, kind, detail,
                    primitive ? null : rawFull, "", -1);
        }

        static String stripTypeArguments(String name) {
            if (name == null) {
                return null;
            }
            int lt = name.indexOf('<');
            return lt >= 0 ? name.substring(0, lt) : name;
        }

        Symbol external(String key, String name, String kind, String detail, String owner,
                        String returnType, int arity) {
            if (name == null || name.isEmpty()) {
                return null;
            }
            Symbol existing = externalSymbolsByKey.get(key);
            if (existing != null) {
                return existing;
            }
            Symbol sym = addSymbol(name, kind, detail, null, null, owner, returnType,
                    0, 0, 0, 0, arity, false);
            externalSymbolsByKey.put(key, sym);
            return sym;
        }

        static String signatureText(JInvokable inv, String fallbackName) {
            String sig = null;
            try {
                if (inv.getSignature() != null) {
                    sig = String.valueOf(inv.getSignature());
                }
            } catch (Throwable ignored) {
                sig = null;
            }
            if (sig == null || sig.isEmpty()) {
                return (fallbackName == null ? "?" : fallbackName) + "()";
            }
            return sig;
        }

        Symbol resolveElement(HNElement element, String contextSource) {
            if (element == null) {
                return null;
            }
            if (element instanceof HNElementLocalVar) {
                HNElementLocalVar e = (HNElementLocalVar) element;
                Symbol s = byDeclaration(e.getDeclaration());
                if (s == null) {
                    s = byLocation(element);
                }
                return s;
            }
            if (element instanceof HNElementField) {
                HNElementField e = (HNElementField) element;
                Symbol s = byDeclaration(e.getDeclaration());
                if (s == null) {
                    s = byLocation(element);
                }
                if (s == null && e.getName() != null) {
                    String owner = e.getDeclaringType() == null ? null : e.getDeclaringType().getName();
                    s = findField(owner, e.getName());
                }
                return s;
            }
            if (element instanceof HNElementMethod) {
                HNElementMethod e = (HNElementMethod) element;
                Symbol s = byDeclaration(e.getDeclaration());
                if (s != null) {
                    return s;
                }
                JInvokable inv = e.getInvokable();
                // `recv.m(args)` is resolved through a converted wrapper that has no declaring type
                // and counts the receiver as first argument: look at the wrapped method instead
                if (inv instanceof net.thevpc.jeep.impl.functions.ConvertedJMethod2
                        && ((net.thevpc.jeep.impl.functions.ConvertedJMethod2) inv).getOther() instanceof JInvokable) {
                    inv = (JInvokable) ((net.thevpc.jeep.impl.functions.ConvertedJMethod2) inv).getOther();
                }
                if (inv != null) {
                    JType declaring = e.getDeclaringType();
                    if (declaring == null && inv instanceof JMethod) {
                        declaring = ((JMethod) inv).getDeclaringType();
                    }
                    int arity = inv.getSignature() == null ? -1 : inv.getSignature().argTypes().length;
                    if (arity > 0 && inv instanceof JMethod && !((JMethod) inv).isStatic()) {
                        arity--; // the receiver is not an argument of the call
                    }
                    s = findMethod(declaring == null ? null : declaring.getName(), inv.getName(), arity);
                    if (s != null) {
                        return s;
                    }
                }
                return null;
            }
            if (element instanceof HNElementConstructor) {
                HNElementConstructor e = (HNElementConstructor) element;
                Symbol s = byDeclaration(e.getDeclaration());
                if (s != null) {
                    return s;
                }
                JType declaring = e.getDeclaringType();
                if (declaring != null) {
                    Symbol ctor = findConstructor(declaring.getName(),
                            e.getInvokable() == null || e.getInvokable().getSignature() == null
                                    ? -1 : e.getInvokable().getSignature().argTypes().length);
                    if (ctor != null) {
                        return ctor;
                    }
                    return findType(declaring.getName());
                }
                return null;
            }
            if (element instanceof HNElementType || element instanceof HNElementIdentifierDef) {
                JType type = null;
                if (element instanceof HNElementType) {
                    type = ((HNElementType) element).getValue();
                } else {
                    type = ((HNElementIdentifierDef) element).getValue();
                }
                return type == null ? null : findType(type.getName());
            }
            Symbol s = byLocation(element);
            return s;
        }

        Symbol byDeclaration(Object declaration) {
            if (declaration == null) {
                return null;
            }
            if (declaration instanceof HNDeclareTokenIdentifier) {
                JToken tok = ((HNDeclareTokenIdentifier) declaration).getToken();
                return byToken(tok, (JNode) declaration);
            }
            if (declaration instanceof HNDeclareInvokable) {
                HNDeclareInvokable inv = (HNDeclareInvokable) declaration;
                JToken tok = inv.getNameToken();
                if (tok != null) {
                    String src = HSharedUtils.getSourceName(inv);
                    if (src != null) {
                        int at = tokenStart(src, tok, 0);
                        Symbol s = findByKey(src, at);
                        if (s != null) {
                            return s;
                        }
                        for (Occurrence o : occurrences) {
                            if (o.declaration && o.declarationId != null && o.sourceName.equals(src)
                                    && o.start == at) {
                                return symbolsById.get(o.declarationId);
                            }
                        }
                    }
                }
                return null;
            }
            if (declaration instanceof HNode) {
                HNode n = (HNode) declaration;
                JToken tok = n.getStartToken();
                String src = HSharedUtils.getSourceName(n);
                if (tok != null && src != null) {
                    Symbol s = findByKey(src, tokenStart(src, tok, 0));
                    if (s != null) {
                        return s;
                    }
                }
            }
            return null;
        }

        Symbol byToken(JToken token, JNode node) {
            if (token == null) {
                return null;
            }
            String src = node == null ? null : HSharedUtils.getSourceName(node);
            if (src == null && token.getSource() != null) {
                src = token.getSource().name();
            }
            if (src == null) {
                return null;
            }
            return findByKey(src, tokenStart(src, token, 0));
        }

        Symbol byLocation(HNElement element) {
            JToken loc = element.getLocation();
            JTextSource src = element.getSource();
            if (loc != null && src != null) {
                Symbol s = findByKey(src.name(), tokenStart(src.name(), loc, 0));
                if (s != null) {
                    return s;
                }
            }
            return null;
        }

        Symbol findByKey(String sourceName, int start) {
            List<Symbol> list = symbolsByDeclKey.get(sourceName + ":" + start);
            return list == null || list.isEmpty() ? null : list.get(0);
        }

        Symbol findType(String name) {
            if (name == null || name.isEmpty()) {
                return null;
            }
            Symbol s = typeByFullName.get(name);
            if (s != null) {
                return s;
            }
            String raw = stripTypeArguments(name);
            if (!raw.equals(name)) {
                s = typeByFullName.get(raw);
                if (s != null) {
                    return s;
                }
            }
            int dot = raw.lastIndexOf('.');
            String simple = dot >= 0 ? raw.substring(dot + 1) : raw;
            return typeBySimpleName.get(simple);
        }

        Symbol findMethod(String ownerFull, String name, int arity) {
            if (name == null) {
                return null;
            }
            List<Symbol> list = new ArrayList<>();
            if (ownerFull != null) {
                addIfPresent(list, methodsByOwnerName.get(ownerFull + "|" + name));
                int dot = ownerFull.lastIndexOf('.');
                if (dot >= 0) {
                    addIfPresent(list, methodsByOwnerName.get(ownerFull.substring(dot + 1) + "|" + name));
                }
            }
            List<Symbol> byName = methodsByName.get(name);
            if (byName != null) {
                for (Symbol c : byName) {
                    // With a known owner a miss means the method is declared later or outside the
                    // project: guessing by name would pick an unrelated type's method
                    // (linkExternalsToProject resolves the late ones). Top-level functions are
                    // reported with a synthetic script owner, so they stay name-matched.
                    if (ownerFull == null || c.parentId == null) {
                        list.add(c);
                    }
                }
            }
            for (Symbol s : list) {
                if (arity < 0 || s.arity == arity) {
                    return s;
                }
            }
            return list.isEmpty() ? null : list.get(0);
        }

        Symbol findField(String ownerFull, String name) {
            if (name == null) {
                return null;
            }
            List<Symbol> list = new ArrayList<>();
            if (ownerFull != null) {
                addIfPresent(list, fieldsByOwnerName.get(ownerFull + "|" + name));
                int dot = ownerFull.lastIndexOf('.');
                if (dot >= 0) {
                    addIfPresent(list, fieldsByOwnerName.get(ownerFull.substring(dot + 1) + "|" + name));
                }
            }
            return list.isEmpty() ? null : list.get(0);
        }

        Symbol findConstructor(String ownerFull, int arity) {
            if (ownerFull == null) {
                return null;
            }
            String simple = ownerFull;
            int dot = simple.lastIndexOf('.');
            if (dot >= 0) {
                simple = simple.substring(dot + 1);
            }
            List<Symbol> list = new ArrayList<>();
            addIfPresent(list, methodsByOwnerName.get(ownerFull + "|" + simple));
            addIfPresent(list, methodsByOwnerName.get(simple + "|" + simple));
            for (Symbol s : list) {
                if ("constructor".equals(s.kind) && (arity < 0 || s.arity == arity)) {
                    return s;
                }
            }
            return null;
        }

        static void addIfPresent(List<Symbol> out, List<Symbol> items) {
            if (items != null) {
                out.addAll(items);
            }
        }

        int tokenStart(String sourceName, JToken token, int fallback) {
            if (token == null) {
                return mapToOriginal(sourceName, fallback);
            }
            return mapToOriginal(sourceName, (int) Math.max(0, token.getStartCharacterNumber()));
        }

        int tokenEnd(String sourceName, JToken token, int fallback) {
            if (token == null) {
                return mapToOriginal(sourceName, fallback);
            }
            int end = (int) Math.max(token.getStartCharacterNumber(), token.getEndCharacterNumber());
            return mapToOriginal(sourceName, end);
        }

        int mapToOriginal(String sourceName, int compiledOffset) {
            SourceMapping mapping = sourceName == null ? null : mappings.get(sourceName);
            if (mapping == null) {
                return Math.max(0, compiledOffset);
            }
            return mapping.toOriginal(compiledOffset);
        }

        boolean isGeneratedToken(String sourceName, JToken token) {
            if (token == null || sourceName == null) {
                return false;
            }
            SourceMapping mapping = mappings.get(sourceName);
            return mapping != null && mapping.isGenerated((int) Math.max(0, token.getStartCharacterNumber()));
        }

        /** Synthetic compiler nodes (generated enum valueOf/values helpers, their parameters, ...)
         * reuse another node's token instead of owning a declaration token; skip them so they
         * cannot shadow the real declaration at the same range. */
        static boolean isSyntheticToken(String expectedName, JToken token) {
            if (expectedName == null || token == null || token.image == null) {
                return false;
            }
            return !expectedName.isEmpty() && !expectedName.equals(token.image);
        }

        boolean hasOtherDeclarationAt(String sourceName, JToken token, String expectedName) {
            if (sourceName == null || token == null) {
                return false;
            }
            int at = tokenStart(sourceName, token, 0);
            List<Symbol> existing = symbolsByDeclKey.get(sourceName + ":" + at);
            if (existing == null) {
                return false;
            }
            for (Symbol s : existing) {
                if (s.name != null && !s.name.equals(expectedName)) {
                    return true;
                }
            }
            return false;
        }
    }
}
