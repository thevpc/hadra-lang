package net.hl.compiler.lsp;

import net.hl.compiler.HL;
import net.hl.compiler.ast.*;
import net.hl.compiler.core.*;
import net.hl.compiler.core.elements.*;
import net.hl.compiler.core.invokables.HLJCompilerContext;
import net.hl.compiler.core.types.HLJTypes;
import net.hl.compiler.index.HIndexerImpl;
import net.hl.compiler.parser.HConstructRegistry;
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

        Snapshot(List<Source> sources, Map<String, String> sourceTexts,
                 Map<String, JCompilationUnit> unitsByName, List<Diagnostic> diagnostics,
                 List<Symbol> symbols, Map<String, Symbol> symbolsById, List<Occurrence> occurrences,
                 Map<String, List<Symbol>> symbolsByDeclKey,
                 HadraLanguage language, HIndexerImpl indexer, String rootId) {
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

        public List<Token> tokens(String sourceName) {
            String text = sourceTexts.get(sourceName);
            List<Token> out = new ArrayList<>();
            if (text == null || text.isEmpty()) {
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
                    int start = tokenStart(token, 0);
                    int end = tokenEnd(token, start);
                    if (start >= text.length()) {
                        break;
                    }
                    if (end <= start) {
                        if (start + 1 <= text.length()) {
                            end = start + 1;
                        } else {
                            break;
                        }
                    }
                    end = Math.min(end, text.length());
                    start = Math.max(0, Math.min(start, end));
                    if (end <= start) {
                        break;
                    }
                    String kind = tokenKind(token);
                    String image = text.substring(start, end);
                    out.add(new Token(image, start, end, kind));
                }
            } catch (Throwable ignored) {
                // return tokens scanned so far
            }
            return out;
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

        public List<CompletionItem> complete(String sourceName, int offset) {
            Map<String, CompletionItem> result = new LinkedHashMap<>();
            JCompilationUnit unit = unitsByName.get(sourceName);
            if (unit != null) {
                try {
                    HCompletion completion = new HCompletion(
                            new DefaultHLProjectContext(language, indexer, rootId));
                    completion.setCompilationUnit(unit);
                    for (JCompletionProposal p : completion.findProposals(offset, 0)) {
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

    private HLSPCompiler() {
    }

    public static Snapshot compile(HadraLanguage language, List<Source> inputSources, String rootId) {
        ClassLoader previousLoader = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(HLSPCompiler.class.getClassLoader());
        try {
            return compile0(language, inputSources, rootId);
        } finally {
            Thread.currentThread().setContextClassLoader(previousLoader);
        }
    }

    private static Snapshot compile0(HadraLanguage language, List<Source> inputSources, String rootId) {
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
        try {
            List<String> texts = new ArrayList<>();
            for (Source s : sources) {
                texts.add(s.text);
            }
            HConstructRegistry.setCurrent(HConstructRegistry.scan(texts));
            for (Source source : sources) {
                DefaultJCompilationUnit unit = new DefaultJCompilationUnit(
                        JTextSourceFactory.fromString(source.text, source.name), context);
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
                int start = token == null ? 0 : (int) Math.max(0, token.getStartCharacterNumber());
                int end = token == null ? start : (int) Math.max(start, token.getEndCharacterNumber());
                if (end <= start) {
                    end = start + 1;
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
                sources, sourceTexts, unitsByName, diagnostics);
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

        Ctx() {
        }

        Ctx(Ctx parent) {
            this.typeSymbol = parent.typeSymbol;
            this.methodSymbol = parent.methodSymbol;
            this.inMethod = parent.inMethod;
            this.ownerType = parent.ownerType;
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
        final List<Symbol> symbols = new ArrayList<>();
        final Map<String, Symbol> symbolsById = new LinkedHashMap<>();
        final List<Occurrence> occurrences = new ArrayList<>();
        final Map<String, List<Symbol>> symbolsByDeclKey = new LinkedHashMap<>();
        final Map<String, Symbol> typeByFullName = new LinkedHashMap<>();
        final Map<String, Symbol> typeBySimpleName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> methodsByOwnerName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> methodsByName = new LinkedHashMap<>();
        final Map<String, List<Symbol>> fieldsByOwnerName = new LinkedHashMap<>();
        int nextId = 0;

        ModelBuilder(HadraLanguage language, HIndexerImpl indexer, String rootId,
                     List<Source> sources, Map<String, String> sourceTexts,
                     Map<String, JCompilationUnit> unitsByName, List<Diagnostic> diagnostics) {
            this.language = language;
            this.indexer = indexer;
            this.rootId = rootId;
            this.sources = sources;
            this.sourceTexts = sourceTexts;
            this.unitsByName = unitsByName;
            this.diagnostics = diagnostics;
        }

        Snapshot snapshot() {
            return new Snapshot(sources, sourceTexts, unitsByName, diagnostics,
                    symbols, symbolsById, occurrences, symbolsByDeclKey,
                    language, indexer, rootId);
        }

        void build() {
            for (Source source : sources) {
                JCompilationUnit unit = unitsByName.get(source.name);
                if (unit == null || unit.getAst() == null) {
                    continue;
                }
                visit(unit.getAst(), source.name, new Ctx());
            }
        }

        void visit(JNode node, String sourceName, Ctx ctx) {
            if (node == null) {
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
                HNDeclareMetaPackage mp = (HNDeclareMetaPackage) node;
                if (mp.getBody() != null) {
                    visit(mp.getBody(), sourceName, ctx);
                }
                return;
            }
            if (node instanceof HNAnnotationCall) {
                HNAnnotationCall ann = (HNAnnotationCall) node;
                if (ann.getArgs() != null) {
                    for (HNode arg : ann.getArgs()) {
                        visit(arg, sourceName, ctx);
                    }
                }
                return;
            }
            if (node instanceof HNImport || node instanceof HNMetaPackageId
                    || node instanceof HNMetaPackageGroup || node instanceof HNMetaPackageArtifact
                    || node instanceof HNMetaPackageVersion) {
                return;
            }
            if (node instanceof HNTypeToken) {
                visitTypeToken((HNTypeToken) node, sourceName, ctx);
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
            String kind = typeKind(node);
            String name = node.getName();
            int start = tokenStart(node.getStartToken(), tokenStart(nameToken, 0));
            int end = tokenEnd(node.getEndToken(), tokenEnd(nameToken, start + name.length()));
            int selStart = tokenStart(nameToken, start);
            int selEnd = tokenEnd(nameToken, selStart + name.length());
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
            String name = node.getName();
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
            int start = tokenStart(node.getStartToken(), tokenStart(nameToken, 0));
            int end = tokenEnd(node.getEndToken(), start);
            int selStart = tokenStart(nameToken, start);
            int selEnd = tokenEnd(nameToken, selStart + name.length());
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
            for (HNDeclareIdentifier arg : node.getArguments()) {
                HNDeclareTokenIdentifier[] tokens = HNodeUtils.flatten(arg.getIdentifierToken());
                for (HNDeclareTokenIdentifier tokenNode : tokens) {
                    JToken tok = tokenNode.getToken();
                    if (tok == null) {
                        continue;
                    }
                    int ps = tokenStart(tok, 0);
                    int pe = tokenEnd(tok, ps + tokenNode.getName().length());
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

        void declareIdentifier(HNDeclareIdentifier node, String sourceName, Ctx ctx) {
            String kind;
            boolean outline;
            if (ctx.inMethod) {
                kind = "variable";
                outline = false;
            } else if (ctx.typeSymbol != null) {
                kind = "field";
                outline = true;
            } else {
                kind = "variable";
                outline = true;
            }
            String typeName = node.getIdentifierTypeNode() == null ? "" : String.valueOf(node.getIdentifierTypeNode());
            HNDeclareTokenIdentifier[] tokens = HNodeUtils.flatten(node.getIdentifierToken());
            for (HNDeclareTokenIdentifier tokenNode : tokens) {
                JToken tok = tokenNode.getToken();
                if (tok == null) {
                    continue;
                }
                String name = tokenNode.getName();
                int start = tokenStart(tok, 0);
                int end = tokenEnd(tok, start + name.length());
                String owner = ctx.typeSymbol == null ? null : ctx.typeSymbol.ownerType;
                Symbol sym = addSymbol(name, kind,
                        (typeName.isEmpty() ? "" : typeName + " ") + name,
                        sourceName,
                        ctx.typeSymbol != null && !ctx.inMethod ? ctx.typeSymbol.id
                                : (ctx.methodSymbol != null && !outline ? ctx.methodSymbol.id : null),
                        owner, typeName, start, end, start, end, -1, outline);
                addDeclaration(sym, sourceName, tok);
                if (ctx.typeSymbol != null && "field".equals(kind)) {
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

        void declareTokenVariable(HNDeclareTokenIdentifier tokenNode, String sourceName, Ctx ctx,
                                  String parentId, String kind, boolean inMethod) {
            JToken tok = tokenNode.getToken();
            if (tok == null) {
                return;
            }
            int start = tokenStart(tok, 0);
            String name = tokenNode.getName();
            int end = tokenEnd(tok, start + name.length());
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
            int start = tokenStart(token, sym.selectionStart);
            int end = tokenEnd(token, sym.selectionEnd);
            Occurrence occ = new Occurrence(sourceName, start, end, sym.id, true);
            occurrences.add(occ);
            symbolsByDeclKey.computeIfAbsent(sourceName + ":" + start, k -> new ArrayList<>()).add(sym);
        }

        void visitTypeToken(HNTypeToken node, String sourceName, Ctx ctx) {
            if (node == null) {
                return;
            }
            JType type = node.getTypeVal();
            String full = type == null ? null : type.getName();
            JToken nameToken = node.getNameToken();
            if (full != null && nameToken != null) {
                Symbol target = findType(full);
                if (target != null) {
                    int start = tokenStart(nameToken, 0);
                    int end = tokenEnd(nameToken, start + String.valueOf(node).length());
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

        void visitIdentifier(HNIdentifier node, String sourceName, Ctx ctx) {
            JToken token = node.getNameToken();
            if (token == null) {
                return;
            }
            Symbol target = resolveElement(node.getElement(), sourceName);
            if (target == null) {
                return;
            }
            int start = tokenStart(token, 0);
            int end = tokenEnd(token, start + token.image.length());
            occurrences.add(new Occurrence(sourceName, start, end, target.id, false));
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
                if (inv != null) {
                    JType declaring = e.getDeclaringType();
                    if (declaring == null && inv instanceof JMethod) {
                        declaring = ((JMethod) inv).getDeclaringType();
                    }
                    int arity = inv.getSignature() == null ? -1 : inv.getSignature().argTypes().length;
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
                        Symbol s = findByKey(src, tokenStart(tok, 0));
                        if (s != null) {
                            return s;
                        }
                        for (Occurrence o : occurrences) {
                            if (o.declaration && o.declarationId != null && o.sourceName.equals(src)
                                    && o.start == tokenStart(tok, 0)) {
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
                    Symbol s = findByKey(src, tokenStart(tok, 0));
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
            return findByKey(src, tokenStart(token, 0));
        }

        Symbol byLocation(HNElement element) {
            JToken loc = element.getLocation();
            JTextSource src = element.getSource();
            if (loc != null && src != null) {
                Symbol s = findByKey(src.name(), tokenStart(loc, 0));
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
            int dot = name.lastIndexOf('.');
            String simple = dot >= 0 ? name.substring(dot + 1) : name;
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
            addIfPresent(list, methodsByName.get(name));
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

        static int tokenStart(JToken token, int fallback) {
            if (token == null) {
                return Math.max(0, fallback);
            }
            return (int) Math.max(0, token.getStartCharacterNumber());
        }

        static int tokenEnd(JToken token, int fallback) {
            if (token == null) {
                return Math.max(0, fallback);
            }
            return (int) Math.max(token.getStartCharacterNumber(), token.getEndCharacterNumber());
        }
    }
}
