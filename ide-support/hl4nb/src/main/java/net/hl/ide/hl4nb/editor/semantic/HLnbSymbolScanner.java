package net.hl.ide.hl4nb.editor.semantic;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.JTokenConfigBuilder;
import net.thevpc.jeep.JTokenType;
import net.thevpc.jeep.JTokenizer;
import net.thevpc.jeep.JTokens;
import net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader;

/**
 * A small, fault-tolerant lexical symbol scanner used to complement the
 * compiler's completion engine. It never parses/evaluates code; it tolerates
 * incomplete statements and is primarily meant to make member completion and
 * local symbol completion useful while the user is still typing.
 */
public final class HLnbSymbolScanner {

    public enum SymbolKind {
        TYPE, FIELD, LOCAL, PARAM, METHOD, CONSTRUCTOR
    }

    public static final class Tok {
        public final String text;
        public final int start;
        public final int end;
        public final int ttype;
        public final boolean identifier;
        public final boolean keyword;
        public final boolean operator;
        public final boolean separator;
        public final boolean literal;

        Tok(String text, int start, int end, int ttype) {
            this.text = text;
            this.start = start;
            this.end = end;
            this.ttype = ttype;
            this.identifier = ttype == JTokenType.TT_IDENTIFIER || ttype == JTokenType.TT_DOLLAR_VAR;
            this.keyword = ttype == JTokenType.TT_KEYWORD;
            this.operator = ttype == JTokenType.TT_OPERATOR;
            this.separator = ttype == JTokenType.TT_SEPARATOR || ttype == JTokenType.TT_GROUP_SEPARATOR;
            this.literal = ttype == JTokenType.TT_NUMBER || ttype == JTokenType.TT_STRING
                    || ttype == JTokenType.TT_TEMPORAL || ttype == JTokenType.TT_REGEX
                    || ttype == JTokenType.TT_STRING_INTERP;
        }

        public boolean is(String s) {
            return text.equals(s);
        }

        @Override
        public String toString() {
            return text + "@" + start + ".." + end;
        }
    }

    public static final class Param {
        public final String typeName;
        public final String name;
        public final int start;
        public final int end;

        Param(String typeName, String name, int start, int end) {
            this.typeName = typeName == null ? "" : typeName;
            this.name = name == null ? "" : name;
            this.start = start;
            this.end = end;
        }
    }

    public static final class Symbol {
        public final SymbolKind kind;
        public final String name;
        public final String typeName;
        public final String returnType;
        public final String ownerType;
        public final List<Param> params;
        public final int start;
        public final int end;
        public final int scopeStart;
        public final int scopeEnd;

        Symbol(SymbolKind kind, String name, String typeName, String returnType,
                String ownerType, List<Param> params, int start, int end,
                int scopeStart, int scopeEnd) {
            this.kind = kind;
            this.name = name;
            this.typeName = typeName == null ? "" : typeName;
            this.returnType = returnType == null ? "" : returnType;
            this.ownerType = ownerType;
            this.params = params == null ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(params));
            this.start = start;
            this.end = end;
            this.scopeStart = scopeStart;
            this.scopeEnd = scopeEnd;
        }
    }

    public static final class TypeDecl {
        public final String name;
        public final String kind;
        public final int start;
        public final int end;
        public final int bodyTokenStart;
        public final int bodyTokenEnd;
        public final List<Symbol> members = new ArrayList<>();

        TypeDecl(String name, String kind, int start, int end, int bodyTokenStart, int bodyTokenEnd) {
            this.name = name;
            this.kind = kind;
            this.start = start;
            this.end = end;
            this.bodyTokenStart = bodyTokenStart;
            this.bodyTokenEnd = bodyTokenEnd;
        }

        public boolean containsOffset(int offset) {
            return offset >= start && offset <= end;
        }
    }

    private static final Set<String> PRIMITIVE_TYPES = new HashSet<>(Arrays.asList(
            "boolean", "byte", "short", "int", "long", "float", "double", "char", "void",
            "bool", "string", "object", "decimal", "bigint", "bigdecimal",
            "int8", "int16", "int32", "int64", "int128", "uint", "ulong",
            "uint8", "uint16", "uint32", "uint64", "uint128", "date", "time", "datetime",
            // Standard Dialect v1: the value types are capitalised (HL-SPEC D14)
            "Bool", "Byte", "Short", "Int", "Long", "Float", "Double", "Char", "String", "Object", "Decimal", "BigInt", "BigDecimal",
            "Int8", "Int16", "Int32", "Int64", "Int128", "UInt8", "UInt16", "UInt32", "UInt64", "UInt128", "Date", "Time", "DateTime"
    ));

    private static final Set<String> DECLARATION_TERMINATORS = new HashSet<>(Arrays.asList(
            ";", "=", ",", ")", "(", "->", "{"
    ));

    public static final class ScanResult {
        public final String text;
        public final List<Tok> tokens;
        public final List<Symbol> symbols;
        public final List<TypeDecl> types;
        public final Map<String, String> directImports;
        public final List<String> wildcardImports;
        public final String packageName;

        ScanResult(String text, List<Tok> tokens, List<Symbol> symbols, List<TypeDecl> types,
                Map<String, String> directImports, List<String> wildcardImports, String packageName) {
            this.text = text;
            this.tokens = Collections.unmodifiableList(tokens);
            this.symbols = Collections.unmodifiableList(symbols);
            this.types = Collections.unmodifiableList(types);
            this.directImports = Collections.unmodifiableMap(directImports);
            this.wildcardImports = Collections.unmodifiableList(wildcardImports);
            this.packageName = packageName == null ? "" : packageName;
        }

        public TypeDecl findType(String name) {
            if (name == null) {
                return null;
            }
            String simple = simpleName(name);
            for (TypeDecl type : types) {
                if (type.name.equals(name) || type.name.equals(simple)) {
                    return type;
                }
            }
            return null;
        }

        public TypeDecl enclosingType(int offset) {
            TypeDecl best = null;
            for (TypeDecl type : types) {
                if (type.containsOffset(offset)
                        && (best == null || (type.end - type.start) < (best.end - best.start))) {
                    best = type;
                }
            }
            return best;
        }

        public Symbol findVisibleSymbol(String name, int caret) {
            if (name == null) {
                return null;
            }
            Symbol best = null;
            int bestScore = Integer.MAX_VALUE;
            for (Symbol symbol : symbols) {
                if (!symbol.name.equals(name)) {
                    continue;
                }
                if (symbol.kind == SymbolKind.TYPE || symbol.kind == SymbolKind.METHOD
                        || symbol.kind == SymbolKind.CONSTRUCTOR) {
                    // Types and functions are visible file-wide.
                    int score = 10000 + Math.abs(caret - symbol.start);
                    if (score < bestScore) {
                        best = symbol;
                        bestScore = score;
                    }
                    continue;
                }
                if (caret < symbol.scopeStart || caret > symbol.scopeEnd + 1) {
                    continue;
                }
                if (symbol.kind == SymbolKind.LOCAL && symbol.start > caret) {
                    continue;
                }
                int score = Math.max(0, symbol.scopeEnd - symbol.scopeStart);
                if (score < bestScore) {
                    best = symbol;
                    bestScore = score;
                }
            }
            return best;
        }
    }

    private HLnbSymbolScanner() {
    }

    public static ScanResult scan(String text) {
        String source = text == null ? "" : text;
        List<Tok> tokens = tokenize(source);
        List<Symbol> symbols = new ArrayList<>();
        List<TypeDecl> types = new ArrayList<>();
        Map<String, String> directImports = new LinkedHashMap<>();
        List<String> wildcardImports = new ArrayList<>();
        String packageName = "";

        // 1. package and imports
        for (int i = 0; i < tokens.size(); i++) {
            Tok t = tokens.get(i);
            if (t.is("package")) {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                while (j < tokens.size() && !tokens.get(j).is(";") && !tokens.get(j).is("{")) {
                    sb.append(tokens.get(j).text);
                    j++;
                }
                packageName = sb.toString();
                int colon = packageName.indexOf(':');
                if (colon > 0) {
                    packageName = packageName.substring(0, colon);
                }
                int hash = packageName.indexOf('#');
                if (hash > 0) {
                    packageName = packageName.substring(0, hash);
                }
                i = j;
            } else if (t.is("import")) {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                while (j < tokens.size() && !tokens.get(j).is(";")) {
                    sb.append(tokens.get(j).text);
                    j++;
                }
                String imp = sb.toString().trim();
                if (imp.startsWith("package")) {
                    imp = imp.substring("package".length());
                }
                int as = imp.indexOf("as");
                String alias = null;
                if (as > 0) {
                    alias = imp.substring(as + 2).trim();
                    imp = imp.substring(0, as).trim();
                }
                if (imp.endsWith(".*")) {
                    wildcardImports.add(imp.substring(0, imp.length() - 2));
                } else if (!imp.isEmpty()) {
                    String simple = simpleName(imp);
                    directImports.put(alias != null && !alias.isEmpty() ? alias : simple, imp);
                }
                i = j;
            }
        }

        // 2. brace matching and depth
        Map<Integer, Integer> braceMatch = new HashMap<>();
        int[] depthBefore = new int[tokens.size()];
        ArrayList<Integer> braceStack = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            depthBefore[i] = depth;
            Tok t = tokens.get(i);
            if (t.is("{")) {
                braceStack.add(i);
                depth++;
            } else if (t.is("}")) {
                if (!braceStack.isEmpty()) {
                    int open = braceStack.remove(braceStack.size() - 1);
                    braceMatch.put(open, i);
                    braceMatch.put(i, open);
                    depth = Math.max(0, depth - 1);
                }
            }
        }

        // 3. type declarations
        Set<String> knownTypeNames = new HashSet<>(PRIMITIVE_TYPES);
        Set<Integer> skipNameTokens = new HashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            Tok t = tokens.get(i);
            boolean typeHead = t.is("type");
            if (!(typeHead || t.is("class") || t.is("interface") || t.is("struct") || t.is("enum") || t.is("record"))) {
                continue;
            }
            if (i > 0 && tokens.get(i - 1).is(".")) {
                continue;
            }
            if (i + 1 >= tokens.size() || !tokens.get(i + 1).identifier) {
                continue;
            }
            if (typeHead && i + 2 < tokens.size() && tokens.get(i + 2).is("=")) {
                continue;// `type Id = Int | String;` is an alias: no class of its own
            }
            Tok nameTok = tokens.get(i + 1);
            int bodyOpen = -1;
            int bodyClose = -1;
            int end = nameTok.end;
            int parDepth = 0;
            for (int j = i + 2; j < tokens.size(); j++) {
                Tok tj = tokens.get(j);
                if (tj.is("(")) {
                    parDepth++;
                } else if (tj.is(")")) {
                    parDepth = Math.max(0, parDepth - 1);
                } else if (tj.is("{") && parDepth == 0) {
                    bodyOpen = j;
                    Integer close = braceMatch.get(j);
                    bodyClose = close == null ? tokens.size() - 1 : close;
                    end = tokens.get(bodyClose).end;
                    break;
                } else if (tj.is(";") && parDepth == 0) {
                    end = tj.end;
                    break;
                }
            }
            TypeDecl type = new TypeDecl(nameTok.text, typeHead ? kindOfTypeDeclaration(tokens, i) : t.text, nameTok.start, end, bodyOpen, bodyClose);
            types.add(type);
            knownTypeNames.add(nameTok.text);
            // primary constructor parameters are fields of the declared type (Standard Dialect v1 and legacy)
            int paramOpen = i + 2;
            if (paramOpen < tokens.size() && tokens.get(paramOpen).is("(")) {
                int paramClose = findMatching(tokens, paramOpen, "(", ")", braceMatch);
                if (paramClose > paramOpen) {
                    List<Param> primaryParams = new ArrayList<>();
                    List<Integer> primaryNameTokens = new ArrayList<>();
                    parseParams(tokens, paramOpen + 1, paramClose, knownTypeNames, primaryParams, primaryNameTokens);
                    skipNameTokens.addAll(primaryNameTokens);
                    for (Param p : primaryParams) {
                        if (p.name.isEmpty()) {
                            continue;
                        }
                        Symbol field = new Symbol(SymbolKind.FIELD, p.name, p.typeName, p.typeName,
                                nameTok.text, Collections.emptyList(), p.start, p.end, type.start, type.end);
                        symbols.add(field);
                        type.members.add(field);
                    }
                }
            }
        }

        // 4. functions and constructors
        for (int i = 0; i < tokens.size(); i++) {
            Tok t = tokens.get(i);
            if (t.is("fun")) {
                parseFunOrCtor(tokens, i, types, symbols, braceMatch, depthBefore, false, knownTypeNames, skipNameTokens);
            } else if (t.is("constructor")) {
                parseFunOrCtor(tokens, i, types, symbols, braceMatch, depthBefore, true, knownTypeNames, skipNameTokens);
            }
        }

        // 5. fields and local variables
        for (int i = 0; i < tokens.size(); i++) {
            Tok t = tokens.get(i);
            if (!t.identifier || skipNameTokens.contains(i)) {
                continue;
            }
            if (isInsidePackageOrImport(tokens, i)) {
                continue;
            }
            if (i > 0 && (tokens.get(i - 1).is(".") || tokens.get(i - 1).is("@") || tokens.get(i - 1).is("fun")
                    || tokens.get(i - 1).is("type") || tokens.get(i - 1).is("class") || tokens.get(i - 1).is("interface")
                    || tokens.get(i - 1).is("struct") || tokens.get(i - 1).is("enum")
                    || tokens.get(i - 1).is("record") || tokens.get(i - 1).is("package")
                    || tokens.get(i - 1).is("import") || tokens.get(i - 1).is("new"))) {
                continue;
            }
            if (i + 1 >= tokens.size()) {
                continue;
            }
            Tok next = tokens.get(i + 1);
            if (!DECLARATION_TERMINATORS.contains(next.text)) {
                continue;
            }
            String declaredType = typeNameBefore(tokens, i, knownTypeNames, directImports);
            if (declaredType == null) {
                continue;
            }
            TypeDecl owner = smallestTypeContaining(types, t.start);
            boolean directMember = owner != null && owner.bodyTokenStart >= 0
                    && i > owner.bodyTokenStart && i < owner.bodyTokenEnd
                    && depthBefore[i] == depthBefore[owner.bodyTokenStart] + 1;
            if (owner != null && i >= owner.bodyTokenStart && i <= owner.bodyTokenEnd) {
                // Inside a class body: either a field or inside a method/nested block
                if (!directMember && isInFunctionHeader(tokens, i)) {
                    continue;
                }
            }
            String typeName = declaredType;
            if ("var".equals(declaredType) || "val".equals(declaredType)) {
                typeName = inferInitializerType(tokens, i, knownTypeNames);
            }
            SymbolKind kind;
            int scopeStart;
            int scopeEnd;
            String ownerName = null;
            if (owner != null && directMember) {
                kind = SymbolKind.FIELD;
                ownerName = owner.name;
                scopeStart = owner.bodyTokenStart >= 0 ? tokens.get(owner.bodyTokenStart).start : 0;
                scopeEnd = owner.bodyTokenEnd >= 0 && owner.bodyTokenEnd < tokens.size()
                        ? tokens.get(owner.bodyTokenEnd).end : source.length();
            } else {
                kind = SymbolKind.LOCAL;
                int[] range = enclosingBraceRange(tokens, i, braceMatch, source.length());
                scopeStart = range[0];
                scopeEnd = range[1];
            }
            Symbol symbol = new Symbol(kind, t.text, typeName, typeName, ownerName,
                    Collections.emptyList(), t.start, Math.max(t.end, next.end), scopeStart, scopeEnd);
            symbols.add(symbol);
            if (owner != null && directMember) {
                owner.members.add(symbol);
            }
        }

        // Deduplicate symbols by kind/name/start
        Map<String, Symbol> dedup = new LinkedHashMap<>();
        for (Symbol symbol : symbols) {
            dedup.putIfAbsent(symbol.kind + ":" + symbol.name + ":" + symbol.start, symbol);
        }
        return new ScanResult(source, tokens, new ArrayList<>(dedup.values()), types,
                directImports, wildcardImports, packageName);
    }

    /**
     * `type Name` declares a class unless an annotation before it gives another kind: `@interface type`, `@enum type`, `@record type`
     * (Standard Dialect v1: the kind of a type is an annotation).
     */
    static String kindOfTypeDeclaration(List<Tok> tokens, int typeIndex) {
        int j = typeIndex - 1;
        while (j >= 1) {
            if (tokens.get(j).is(")")) {
                int depth = 0;
                int k = j;
                for (; k >= 0; k--) {
                    if (tokens.get(k).is(")")) {
                        depth++;
                    } else if (tokens.get(k).is("(")) {
                        depth--;
                        if (depth == 0) {
                            break;
                        }
                    }
                }
                j = k - 1;
                continue;
            }
            if ((tokens.get(j).identifier || tokens.get(j).keyword) && tokens.get(j - 1).is("@")) {
                String name = tokens.get(j).text;
                if (name.equals("interface") || name.equals("enum") || name.equals("record")) {
                    return name;
                }
                j -= 2;
                continue;
            }
            break;
        }
        return "class";
    }

    private static boolean isInsidePackageOrImport(List<Tok> tokens, int index) {
        for (int i = index - 1; i >= 0; i--) {
            Tok t = tokens.get(i);
            if (t.is(";") || t.is("{") || t.is("}")) {
                return false;
            }
            if (t.is("package") || t.is("import")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInFunctionHeader(List<Tok> tokens, int index) {
        // Parameter names/return type tokens immediately surrounding a 'fun'/'constructor'
        for (int i = index - 1; i >= 0 && i >= index - 12; i--) {
            Tok t = tokens.get(i);
            if (t.is("fun") || t.is("constructor")) {
                return true;
            }
            if (t.is(";") || t.is("{") || t.is("}")) {
                return false;
            }
        }
        return false;
    }

    private static void parseFunOrCtor(List<Tok> tokens, int keywordIdx, List<TypeDecl> types,
            List<Symbol> symbols, Map<Integer, Integer> braceMatch, int[] depthBefore,
            boolean constructorKeyword, Set<String> knownTypeNames, Set<Integer> skipNameTokens) {
        int openParen = -1;
        for (int i = keywordIdx + 1; i < tokens.size(); i++) {
            Tok t = tokens.get(i);
            if (t.is("(")) {
                openParen = i;
                break;
            }
            if (t.is(";") || t.is("{") || t.is("}")) {
                return;
            }
        }
        if (openParen < 1) {
            return;
        }
        int closeParen = findMatching(tokens, openParen, "(", ")", braceMatch);
        if (closeParen < 0) {
            closeParen = tokens.size() - 1;
        }
        Tok nameTok = tokens.get(openParen - 1);
        TypeDecl owner = smallestTypeContaining(types, tokens.get(keywordIdx).start);
        boolean isCtor = constructorKeyword || nameTok.is("this") || nameTok.is("constructor")
                || (owner != null && nameTok.text.equals(owner.name) && owner.bodyTokenStart < 0);
        if (!nameTok.identifier && !isCtor) {
            // Operator declarations: use the token after 'operator' if present.
            if (keywordIdx + 1 < tokens.size() && tokens.get(keywordIdx + 1).is("operator")) {
                nameTok = tokens.get(keywordIdx + 1);
            } else {
                return;
            }
        }
        if (nameTok.identifier) {
            skipNameTokens.add(openParen - 1);
        }
        String name = isCtor
                ? (owner != null ? owner.name : (nameTok.identifier ? nameTok.text : "constructor"))
                : nameTok.text;

        List<Param> params = new ArrayList<>();
        List<Integer> paramNameTokens = new ArrayList<>();
        parseParams(tokens, openParen + 1, closeParen, knownTypeNames, params, paramNameTokens);
        skipNameTokens.addAll(paramNameTokens);

        String returnType = "";
        if (!isCtor) {
            returnType = typeNameBefore(tokens, openParen - 1, knownTypeNames, Collections.emptyMap());
            if ("var".equals(returnType) || "val".equals(returnType)) {
                returnType = "";
            }
            if (returnType == null) {
                returnType = "";
            }
        }

        int endOffset = nameTok.end;
        int j = closeParen + 1;
        // skip optional throws-like tokens until body/arrow/semicolon
        while (j < tokens.size()) {
            Tok tj = tokens.get(j);
            if (tj.is("{")) {
                Integer close = braceMatch.get(j);
                int closeIdx = close == null ? tokens.size() - 1 : close;
                endOffset = tokens.get(closeIdx).end;
                break;
            }
            if (tj.is("->")) {
                int k = j + 1;
                int pd = 0;
                while (k < tokens.size()) {
                    Tok tk = tokens.get(k);
                    if (tk.is("(")) {
                        pd++;
                    } else if (tk.is(")")) {
                        pd = Math.max(0, pd - 1);
                    } else if (tk.is(";") && pd == 0) {
                        break;
                    }
                    k++;
                }
                endOffset = k < tokens.size() ? tokens.get(k).end : tokens.get(tokens.size() - 1).end;
                break;
            }
            if (tj.is(";")) {
                endOffset = tj.end;
                break;
            }
            if (tj.is("}")) {
                endOffset = tokens.get(j - 1).end;
                break;
            }
            j++;
        }
        SymbolKind kind = isCtor ? SymbolKind.CONSTRUCTOR : SymbolKind.METHOD;
        String ownerName = owner == null ? null : owner.name;
        int methodStart = tokens.get(keywordIdx).start;
        Symbol method = new Symbol(kind, name, returnType, returnType, ownerName, params,
                nameTok.start, endOffset, methodStart, endOffset);
        symbols.add(method);
        if (owner != null) {
            owner.members.add(method);
        }
        for (Param p : params) {
            if (p.name.isEmpty()) {
                continue;
            }
            symbols.add(new Symbol(SymbolKind.PARAM, p.name, p.typeName, p.typeName, ownerName,
                    Collections.emptyList(), p.start, p.end, methodStart, endOffset));
        }
    }

    private static void parseParams(List<Tok> tokens, int from, int to, Set<String> knownTypeNames,
            List<Param> params, List<Integer> paramNameTokens) {
        int segmentStart = from;
        int angle = 0;
        int bracket = 0;
        int paren = 0;
        for (int i = from; i <= to; i++) {
            boolean end = i == to;
            if (!end) {
                Tok t = tokens.get(i);
                if (t.is("<")) {
                    angle++;
                } else if (t.is(">")) {
                    angle = Math.max(0, angle - 1);
                } else if (t.is("[")) {
                    bracket++;
                } else if (t.is("]")) {
                    bracket = Math.max(0, bracket - 1);
                } else if (t.is("(")) {
                    paren++;
                } else if (t.is(")")) {
                    paren = Math.max(0, paren - 1);
                }
                if (!(t.is(",") && angle == 0 && bracket == 0 && paren == 0)) {
                    continue;
                }
            }
            int segmentEnd = i; // exclusive
            if (segmentEnd > segmentStart) {
                int nameIdx = -1;
                for (int k = segmentEnd - 1; k >= segmentStart; k--) {
                    Tok tk = tokens.get(k);
                    if (tk.identifier) {
                        nameIdx = k;
                        break;
                    }
                    if (!tk.is("]") && !tk.is("[") && !tk.is("?") && !tk.is("!")) {
                        break;
                    }
                }
                if (nameIdx >= segmentStart) {
                    Tok nt = tokens.get(nameIdx);
                    String type = "";
                    if (nameIdx > segmentStart) {
                        StringBuilder sb = new StringBuilder();
                        for (int k = segmentStart; k < nameIdx; k++) {
                            Tok tk = tokens.get(k);
                            if (tk.is("@") || tk.identifier && k == segmentStart && tk.text.startsWith("@")) {
                                continue;
                            }
                            sb.append(tk.text);
                        }
                        type = sb.toString();
                        if (type.isEmpty() || "var".equals(type) || "val".equals(type)) {
                            type = typeNameBefore(tokens, nameIdx, knownTypeNames, Collections.emptyMap());
                            if (type == null) {
                                type = "";
                            }
                        }
                    }
                    params.add(new Param(type, nt.text, nt.start, nt.end));
                    paramNameTokens.add(nameIdx);
                }
            }
            segmentStart = i + 1;
        }
    }

    private static int findMatching(List<Tok> tokens, int open, String openText, String closeText,
            Map<Integer, Integer> braceMatch) {
        if ("{".equals(openText)) {
            Integer close = braceMatch.get(open);
            return close == null ? -1 : close;
        }
        int depth = 0;
        for (int i = open; i < tokens.size(); i++) {
            if (tokens.get(i).is(openText)) {
                depth++;
            } else if (tokens.get(i).is(closeText)) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static TypeDecl smallestTypeContaining(List<TypeDecl> types, int offset) {
        TypeDecl best = null;
        for (TypeDecl type : types) {
            if (type.containsOffset(offset)
                    && (best == null || (type.end - type.start) < (best.end - best.start))) {
                best = type;
            }
        }
        return best;
    }

    private static int[] enclosingBraceRange(List<Tok> tokens, int tokenIndex,
            Map<Integer, Integer> braceMatch, int textLength) {
        int depth = 0;
        for (int i = tokenIndex - 1; i >= 0; i--) {
            Tok t = tokens.get(i);
            if (t.is("}")) {
                depth++;
            } else if (t.is("{")) {
                if (depth == 0) {
                    Integer close = braceMatch.get(i);
                    int end = close == null ? textLength : tokens.get(close).end;
                    return new int[]{t.start, end};
                }
                depth--;
            }
        }
        return new int[]{0, textLength};
    }

    private static String inferInitializerType(List<Tok> tokens, int nameIdx, Set<String> knownTypes) {
        int eq = -1;
        for (int i = nameIdx + 1; i < tokens.size() && i < nameIdx + 10; i++) {
            Tok t = tokens.get(i);
            if (t.is("=")) {
                eq = i;
                break;
            }
            if (t.is(";") || t.is(")") || t.is(",")) {
                break;
            }
        }
        if (eq < 0 || eq + 1 >= tokens.size()) {
            return "";
        }
        Tok first = tokens.get(eq + 1);
        if (first.literal) {
            if (first.ttype == JTokenType.TT_STRING || first.ttype == JTokenType.TT_STRING_INTERP) {
                return "String";
            }
            if (first.ttype == JTokenType.TT_NUMBER) {
                return (first.text.contains(".") || first.text.toLowerCase().contains("f")
                        || first.text.toLowerCase().contains("d")) ? "double" : "int";
            }
            return "";
        }
        if (first.is("true") || first.is("false")) {
            return "boolean";
        }
        if (first.is("new") && eq + 2 < tokens.size() && tokens.get(eq + 2).identifier) {
            return tokens.get(eq + 2).text;
        }
        if (first.identifier || first.keyword) {
            if (PRIMITIVE_TYPES.contains(first.text)) {
                return first.text;
            }
            if (first.identifier && (Character.isUpperCase(first.text.charAt(0))
                    || knownTypes.contains(first.text))) {
                return first.text;
            }
        }
        return "";
    }

    private static String typeNameBefore(List<Tok> tokens, int nameIdx, Set<String> knownTypes,
            Map<String, String> directImports) {
        int j = nameIdx - 1;
        if (j < 0) {
            return null;
        }
        StringBuilder suffix = new StringBuilder();
        // array suffix
        while (j >= 1 && tokens.get(j).is("]") && tokens.get(j - 1).is("[")) {
            suffix.insert(0, "[]");
            j -= 2;
        }
        // generic suffix: find matching '<'
        if (j >= 0 && tokens.get(j).is(">")) {
            int depth = 0;
            int k = j;
            for (; k >= 0; k--) {
                if (tokens.get(k).is(">")) {
                    depth++;
                } else if (tokens.get(k).is("<")) {
                    depth--;
                    if (depth == 0) {
                        k--;
                        break;
                    }
                }
            }
            if (k < 0) {
                return null;
            }
            j = k;
        }
        if (j < 0) {
            return null;
        }
        Tok typeTok = tokens.get(j);
        if (!isTypeLike(typeTok, knownTypes, directImports)) {
            return null;
        }
        int start = j;
        while (start >= 2 && tokens.get(start - 1).is(".") && tokens.get(start - 2).identifier) {
            start -= 2;
        }
        StringBuilder sb = new StringBuilder();
        for (int k = start; k <= j; k++) {
            sb.append(tokens.get(k).text);
        }
        sb.append(suffix);
        return sb.toString();
    }

    private static boolean isTypeLike(Tok tok, Set<String> knownTypes, Map<String, String> directImports) {
        if (tok.keyword) {
            return PRIMITIVE_TYPES.contains(tok.text) || "var".equals(tok.text) || "val".equals(tok.text);
        }
        if (!tok.identifier) {
            return false;
        }
        if (knownTypes.contains(tok.text) || directImports.containsKey(tok.text)) {
            return true;
        }
        return !tok.text.isEmpty() && Character.isUpperCase(tok.text.charAt(0));
    }

    private static List<Tok> tokenize(String text) {
        List<Tok> tokens = new ArrayList<>();
        if (text.isEmpty()) {
            return tokens;
        }
        try {
            JTokens tokensApi = HadraLanguageSingleton.HADRA_LANGUAGE.tokens();
            JTokenizer tokenizer = tokensApi.of(
                    new DefaultJTokenizerReader(new StringReader(text)),
                    new JTokenConfigBuilder(tokensApi.config()));
            int guard = text.length() * 4 + 1000;
            while (tokens.size() < guard) {
                JToken token = tokenizer.next();
                if (token == null || token.isEOF()) {
                    break;
                }
                if (token.def != null && (token.def.ttype == JTokenType.TT_WHITESPACE
                        || token.def.ttype == JTokenType.TT_LINE_COMMENTS
                        || token.def.ttype == JTokenType.TT_BLOCK_COMMENTS)) {
                    continue;
                }
                String image = token.image;
                if (image == null || image.isEmpty()) {
                    continue;
                }
                int start = Math.max(0, token.startCharacterNumber);
                int end = Math.max(start, token.endCharacterNumber);
                if (start > text.length()) {
                    break;
                }
                end = Math.min(end, text.length());
                if (end == start) {
                    // Defensive: never loop forever on a malformed token.
                    if (start < text.length()) {
                        image = text.substring(start, start + 1);
                        end = start + 1;
                    } else {
                        break;
                    }
                } else if (image.length() != end - start) {
                    image = text.substring(start, end);
                }
                int ttype = token.def != null ? token.def.ttype : JTokenType.TT_NOTHING;
                tokens.add(new Tok(image, start, end, ttype));
            }
        } catch (Throwable ignored) {
            // Return the tokens scanned so far; the editor stays responsive.
        }
        return tokens;
    }

    public static boolean isIdentifierPart(char c) {
        return Character.isJavaIdentifierPart(c) || c == '$'
                || (c >= '\u00B2' && c <= '\u00B3')
                || (c >= '\u00B9' && c <= '\u00B9')
                || (c >= '\u2070' && c <= '\u209F');
    }

    public static String simpleName(String qualified) {
        if (qualified == null) {
            return "";
        }
        String s = qualified.trim();
        int generic = s.indexOf('<');
        if (generic >= 0) {
            s = s.substring(0, generic);
        }
        while (s.endsWith("[]")) {
            s = s.substring(0, s.length() - 2);
        }
        int dot = s.lastIndexOf('.');
        return dot >= 0 ? s.substring(dot + 1) : s;
    }
}
