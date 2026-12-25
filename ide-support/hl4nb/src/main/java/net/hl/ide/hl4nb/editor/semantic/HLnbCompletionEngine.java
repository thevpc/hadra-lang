package net.hl.ide.hl4nb.editor.semantic;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;

import net.hl.compiler.index.AnnInfo;
import net.hl.compiler.index.HIndexedClass;
import net.hl.compiler.index.HIndexedConstructor;
import net.hl.compiler.index.HIndexedField;
import net.hl.compiler.index.HIndexedMethod;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.hl.ide.hl4nb.project.HLnbProjectState;
import net.thevpc.jeep.JTokenType;
import net.thevpc.jeep.core.JIndexQuery;

/**
 * Completion engine independent from the NetBeans completion API. It merges
 * lightweight lexical symbols with the HadraLang/Jeep index (JDK + project
 * types) so completion remains useful even when the compiler's AST completion
 * does not support a construct yet.
 */
public final class HLnbCompletionEngine {

    private static final Logger LOG = Logger.getLogger(HLnbCompletionEngine.class.getName());
    private static final int MAX_ITEMS = 600;

    private static final List<String> ALL_KEYWORDS = loadKeywords();
    private static final List<String> CORE_KEYWORDS = Arrays.asList(
            "fun", "var", "val", "class", "interface", "extends", "return", "if", "else",
            "for", "while", "do", "switch", "case", "default", "break", "continue",
            "try", "catch", "finally", "throw", "this", "super", "true", "false", "null",
            "package", "import", "public", "private", "protected", "static", "final",
            "operator", "constructor", "record", "struct", "is", "in"
    );
    private static final List<StdlibFunction> STDLIB = loadStdlibFunctions();
    private static final Set<String> PRIMITIVES = new LinkedHashSet<>(Arrays.asList(
            "boolean", "byte", "short", "int", "long", "float", "double", "char", "void"
    ));

    private HLnbCompletionEngine() {
    }

    public static List<HLnbCompletionItem> complete(String text, int caret, HLnbProjectState state) {
        if (state == null) {
            return Collections.emptyList();
        }
        String source = text == null ? "" : text;
        int offset = Math.max(0, Math.min(caret, source.length()));
        HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(source);
        int prefixStart = offset;
        while (prefixStart > 0 && HLnbSymbolScanner.isIdentifierPart(source.charAt(prefixStart - 1))) {
            prefixStart--;
        }
        String prefix = source.substring(prefixStart, offset);
        List<HLnbCompletionItem> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        state.ensureSdk();
        synchronized (state.lock()) {
            int dotIndex = previousNonWhitespace(source, prefixStart - 1);
            if (dotIndex >= 0 && source.charAt(dotIndex) == '.') {
                String receiver = extractReceiver(source, dotIndex);
                if (!receiver.isEmpty()) {
                    addMemberCompletions(items, seen, scan, state, receiver, offset, prefix, prefixStart);
                }
                return limit(items);
            }

            addSymbolCompletions(items, seen, scan, offset, prefix, prefixStart);
            addScannerTypeCompletions(items, seen, scan, prefix, prefixStart);
            addKeywordCompletions(items, seen, prefix, prefixStart);
            addIndexTypeCompletions(items, seen, scan, state, prefix, prefixStart);
            addStdlibCompletions(items, seen, prefix, prefixStart);
        }
        return limit(items);
    }

    private static List<HLnbCompletionItem> limit(List<HLnbCompletionItem> items) {
        items.sort((a, b) -> {
            int c = a.sortText.compareTo(b.sortText);
            if (c != 0) {
                return c;
            }
            return a.name.compareTo(b.name);
        });
        if (items.size() > MAX_ITEMS) {
            return new ArrayList<>(items.subList(0, MAX_ITEMS));
        }
        return items;
    }

    private static int previousNonWhitespace(String text, int from) {
        int i = from;
        while (i >= 0 && Character.isWhitespace(text.charAt(i))) {
            i--;
        }
        return i;
    }

    private static String extractReceiver(String text, int dotIndex) {
        int end = dotIndex - 1;
        while (end >= 0 && Character.isWhitespace(text.charAt(end))) {
            end--;
        }
        if (end >= 0 && text.charAt(end) == '?') {
            end--;
            while (end >= 0 && Character.isWhitespace(text.charAt(end))) {
                end--;
            }
        }
        int start = end;
        while (start >= 0 && HLnbSymbolScanner.isIdentifierPart(text.charAt(start))) {
            start--;
        }
        if (end < start + 1) {
            return "";
        }
        return text.substring(start + 1, end + 1);
    }

    private static void addSymbolCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            HLnbSymbolScanner.ScanResult scan, int caret, String prefix, int anchor) {
        for (HLnbSymbolScanner.Symbol symbol : scan.symbols) {
            if (!symbol.name.startsWith(prefix)) {
                continue;
            }
            if (symbol.kind == HLnbSymbolScanner.SymbolKind.LOCAL
                    || symbol.kind == HLnbSymbolScanner.SymbolKind.PARAM
                    || symbol.kind == HLnbSymbolScanner.SymbolKind.FIELD) {
                if (caret < symbol.scopeStart || caret > symbol.scopeEnd + 1) {
                    continue;
                }
                if (symbol.kind == HLnbSymbolScanner.SymbolKind.LOCAL && symbol.start > caret) {
                    continue;
                }
            }
            switch (symbol.kind) {
                case METHOD: {
                    String lhs = symbol.name + "(" + formatParams(symbol.params) + ")";
                    add(items, seen, new HLnbCompletionItem(
                            symbol.name,
                            symbol.name + "(",
                            "02_method:" + symbol.name,
                            lhs,
                            symbol.returnType,
                            "fun " + lhs + (symbol.returnType.isEmpty() ? "" : " : " + symbol.returnType),
                            HLnbCompletionItem.Kind.METHOD,
                            anchor));
                    break;
                }
                case CONSTRUCTOR: {
                    String lhs = symbol.name + "(" + formatParams(symbol.params) + ")";
                    add(items, seen, new HLnbCompletionItem(
                            symbol.name,
                            symbol.name + "(",
                            "02_method:" + symbol.name,
                            lhs,
                            "",
                            "constructor " + lhs,
                            HLnbCompletionItem.Kind.CONSTRUCTOR,
                            anchor));
                    break;
                }
                case FIELD: {
                    add(items, seen, new HLnbCompletionItem(
                            symbol.name,
                            symbol.name,
                            "03_field:" + symbol.name,
                            symbol.name,
                            symbol.typeName,
                            describeField(symbol.typeName, symbol.name),
                            HLnbCompletionItem.Kind.FIELD,
                            anchor));
                    break;
                }
                default: {
                    HLnbCompletionItem.Kind kind = symbol.kind == HLnbSymbolScanner.SymbolKind.PARAM
                            ? HLnbCompletionItem.Kind.PARAMETER : HLnbCompletionItem.Kind.VARIABLE;
                    add(items, seen, new HLnbCompletionItem(
                            symbol.name,
                            symbol.name,
                            (kind == HLnbCompletionItem.Kind.PARAMETER ? "01_var:" : "01_var:") + symbol.name,
                            symbol.name,
                            symbol.typeName,
                            describeField(symbol.typeName, symbol.name),
                            kind,
                            anchor));
                    break;
                }
            }
        }
    }

    private static String describeField(String type, String name) {
        if (type == null || type.isEmpty()) {
            return name;
        }
        return type + " " + name;
    }

    private static String formatParams(List<HLnbSymbolScanner.Param> params) {
        StringBuilder sb = new StringBuilder();
        for (HLnbSymbolScanner.Param p : params) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            if (p.typeName != null && !p.typeName.isEmpty()) {
                sb.append(p.typeName).append(' ');
            }
            sb.append(p.name);
        }
        return sb.toString();
    }

    private static String formatIndexedParams(String[] types, String[] names) {
        StringBuilder sb = new StringBuilder();
        int count = Math.max(types == null ? 0 : types.length, names == null ? 0 : names.length);
        for (int i = 0; i < count; i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            String type = types != null && i < types.length ? shortType(types[i]) : "";
            String name = names != null && i < names.length ? names[i] : ("arg" + i);
            if (type != null && !type.isEmpty()) {
                sb.append(type).append(' ');
            }
            if (name == null || name.isEmpty()) {
                name = "arg" + i;
            }
            sb.append(name);
        }
        return sb.toString();
    }

    private static String formatTypeList(String[] types) {
        StringBuilder sb = new StringBuilder();
        if (types != null) {
            for (String type : types) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(shortType(type));
            }
        }
        return sb.toString();
    }

    private static String shortType(String type) {
        if (type == null) {
            return "";
        }
        String s = type;
        int dot = s.lastIndexOf('.');
        if (dot >= 0 && dot < s.length() - 1) {
            s = s.substring(dot + 1);
        }
        return s;
    }

    private static void addScannerTypeCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            HLnbSymbolScanner.ScanResult scan, String prefix, int anchor) {
        for (HLnbSymbolScanner.TypeDecl type : scan.types) {
            if (!type.name.startsWith(prefix)) {
                continue;
            }
            HLnbCompletionItem.Kind kind = "interface".equals(type.kind)
                    ? HLnbCompletionItem.Kind.INTERFACE : HLnbCompletionItem.Kind.CLASS;
            add(items, seen, new HLnbCompletionItem(
                    type.name,
                    type.name,
                    "04_type:" + type.name,
                    type.name,
                    scan.packageName,
                    "type " + type.kind + " " + type.name,
                    kind,
                    anchor));
        }
    }

    private static void addKeywordCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            String prefix, int anchor) {
        List<String> source = prefix.isEmpty() ? CORE_KEYWORDS : ALL_KEYWORDS;
        for (String keyword : source) {
            if (keyword == null || keyword.isEmpty() || !keyword.startsWith(prefix)) {
                continue;
            }
            add(items, seen, new HLnbCompletionItem(
                    keyword,
                    keyword,
                    "00_keyword:" + keyword,
                    keyword,
                    "",
                    "keyword",
                    HLnbCompletionItem.Kind.KEYWORD,
                    anchor));
        }
    }

    private static void addIndexTypeCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            HLnbSymbolScanner.ScanResult scan, HLnbProjectState state, String prefix, int anchor) {
        Map<String, HIndexedClass> candidates = new LinkedHashMap<>();
        if (!prefix.isEmpty()) {
            for (HIndexedClass type : state.commonTypes()) {
                if (type != null && type.getSimpleName() != null
                        && type.getSimpleName().startsWith(prefix)) {
                    candidates.putIfAbsent(type.getFullName(), type);
                }
            }
            try {
                for (HIndexedClass type : state.indexer().searchTypes()) {
                    if (type != null && type.getSimpleName() != null
                            && type.getSimpleName().startsWith(prefix)) {
                        candidates.putIfAbsent(type.getFullName(), type);
                    }
                }
            } catch (Throwable ex) {
                LOG.log(Level.FINE, "Unable to query indexed types", ex);
            }
        }
        for (Map.Entry<String, String> imp : scan.directImports.entrySet()) {
            if (imp.getKey().startsWith(prefix)) {
                try {
                    HIndexedClass type = state.indexer().searchType(imp.getValue());
                    if (type != null) {
                        candidates.putIfAbsent(type.getFullName(), type);
                    }
                } catch (Throwable ignored) {
                    // best effort
                }
            }
        }
        int added = 0;
        for (HIndexedClass type : candidates.values()) {
            if (added++ > 250) {
                break;
            }
            String simple = type.getSimpleName();
            if (simple == null || simple.isEmpty() || !simple.startsWith(prefix)) {
                continue;
            }
            if (type.getAnnotations() != null && hasModifier(type.getAnnotations(), "private")) {
                continue;
            }
            add(items, seen, new HLnbCompletionItem(
                    simple,
                    simple,
                    "04_type:" + simple,
                    simple,
                    type.getPackageName(),
                    "type " + type.getFullName(),
                    HLnbCompletionItem.Kind.CLASS,
                    anchor));
        }
        // Imported aliases are not always in commonTypes yet.
        for (Map.Entry<String, String> imp : scan.directImports.entrySet()) {
            String simple = imp.getKey();
            if (!simple.startsWith(prefix)) {
                continue;
            }
            add(items, seen, new HLnbCompletionItem(
                    simple,
                    simple,
                    "04_type:" + simple,
                    simple,
                    imp.getValue(),
                    "import " + imp.getValue(),
                    HLnbCompletionItem.Kind.CLASS,
                    anchor));
        }
    }

    private static void addStdlibCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            String prefix, int anchor) {
        for (StdlibFunction fn : STDLIB) {
            if (!fn.name.startsWith(prefix)) {
                continue;
            }
            add(items, seen, new HLnbCompletionItem(
                    fn.name,
                    fn.name + "(",
                    "02_method:" + fn.name,
                    fn.lhs,
                    fn.returnType,
                    "stdlib " + fn.lhs + (fn.returnType.isEmpty() ? "" : " : " + fn.returnType),
                    HLnbCompletionItem.Kind.METHOD,
                    anchor));
        }
    }

    private static void addMemberCompletions(List<HLnbCompletionItem> items, Set<String> seen,
            HLnbSymbolScanner.ScanResult scan, HLnbProjectState state,
            String receiver, int caret, String prefix, int anchor) {
        String rawType = resolveReceiverType(receiver, scan, caret);
        if (rawType == null || rawType.isEmpty()) {
            return;
        }
        // 1. members declared in this file
        HLnbSymbolScanner.TypeDecl localType = scan.findType(rawType);
        if (localType != null) {
            for (HLnbSymbolScanner.Symbol member : localType.members) {
                if (member.name == null || !member.name.startsWith(prefix)) {
                    continue;
                }
                switch (member.kind) {
                    case METHOD:
                        addMemberItem(items, seen, member.kind, member.name, member.returnType,
                                member.params, anchor);
                        break;
                    case FIELD:
                        add(items, seen, new HLnbCompletionItem(
                                member.name,
                                member.name,
                                "03_field:" + member.name,
                                member.name,
                                member.typeName,
                                describeField(member.typeName, member.name),
                                HLnbCompletionItem.Kind.FIELD,
                                anchor));
                        break;
                    case CONSTRUCTOR:
                        break;
                    default:
                        break;
                }
            }
        }
        // 2. members from the compiler index (JDK and indexed project types)
        HIndexedClass indexed = resolveIndexedType(rawType, scan, state);
        if (indexed != null && indexed.getFullName() != null) {
            String fullName = indexed.getFullName();
            try {
                Set<HIndexedMethod> methods = state.indexer().searchMethods(fullName, null, true);
                int count = 0;
                if (methods != null) {
                    for (HIndexedMethod method : methods) {
                        if (count++ > 400) {
                            break;
                        }
                        if (method == null || method.getName() == null
                                || method.getName().startsWith("<")
                                || !method.getName().startsWith(prefix)
                                || !isPublic(method.getAnnotations())) {
                            continue;
                        }
                        String lhs = method.getName() + "("
                                + formatIndexedParams(method.getParameterTypes(), method.getParameterNames()) + ")";
                        HLnbCompletionItem.Kind kind = "constructor".equals(method.getName())
                                ? HLnbCompletionItem.Kind.CONSTRUCTOR : HLnbCompletionItem.Kind.METHOD;
                        add(items, seen, new HLnbCompletionItem(
                                method.getName(),
                                method.getName() + "(",
                                "02_method:" + method.getName(),
                                lhs,
                                shortType(method.getReturnType()),
                                fullName + "." + lhs
                                        + (method.getReturnType() == null || method.getReturnType().isEmpty()
                                                ? "" : " : " + shortType(method.getReturnType())),
                                kind,
                                anchor));
                    }
                }
                Set<HIndexedField> fields = state.indexer().searchFields(fullName, null, true);
                if (fields != null) {
                    for (HIndexedField field : fields) {
                        if (field == null || field.getName() == null
                                || !field.getName().startsWith(prefix)
                                || !isPublic(field.getAnnotations())) {
                            continue;
                        }
                        add(items, seen, new HLnbCompletionItem(
                                field.getName(),
                                field.getName(),
                                "03_field:" + field.getName(),
                                field.getName(),
                                shortType(field.getType()),
                                fullName + "." + field.getName()
                                        + (field.getType() == null || field.getType().isEmpty()
                                                ? "" : " : " + shortType(field.getType())),
                                HLnbCompletionItem.Kind.FIELD,
                                anchor));
                    }
                }
                Set<HIndexedConstructor> constructors = state.indexer().searchConstructors(fullName);
                if (constructors != null && receiverLooksLikeType(receiver, scan)) {
                    for (HIndexedConstructor ctor : constructors) {
                        if (ctor == null || !isPublic(ctor.getAnnotations())) {
                            continue;
                        }
                        String simple = indexed.getSimpleName();
                        if (!simple.startsWith(prefix)) {
                            continue;
                        }
                        String lhs = simple + "("
                                + formatIndexedParams(ctor.getParameterTypes(), ctor.getParameterNames()) + ")";
                        add(items, seen, new HLnbCompletionItem(
                                simple,
                                simple + "(",
                                "02_method:" + simple,
                                lhs,
                                "",
                                fullName + "." + lhs,
                                HLnbCompletionItem.Kind.CONSTRUCTOR,
                                anchor));
                    }
                }
                for (HIndexedClass nested : state.indexer().searchTypes(
                        new JIndexQuery().whereEq("declaringType", fullName))) {
                    if (nested == null || nested.getSimpleName() == null
                            || !nested.getSimpleName().startsWith(prefix)) {
                        continue;
                    }
                    add(items, seen, new HLnbCompletionItem(
                            nested.getSimpleName(),
                            nested.getSimpleName(),
                            "04_type:" + nested.getSimpleName(),
                            nested.getSimpleName(),
                            fullName,
                            "type " + nested.getFullName(),
                            HLnbCompletionItem.Kind.CLASS,
                            anchor));
                }
            } catch (Throwable ex) {
                LOG.log(Level.FINE, "Unable to query members of " + fullName, ex);
            }
        }
    }

    private static boolean receiverLooksLikeType(String receiver, HLnbSymbolScanner.ScanResult scan) {
        if (receiver == null || receiver.isEmpty()) {
            return false;
        }
        if (scan.findType(receiver) != null || scan.directImports.containsKey(receiver)) {
            return true;
        }
        return Character.isUpperCase(receiver.charAt(0));
    }

    private static void addMemberItem(List<HLnbCompletionItem> items, Set<String> seen,
            HLnbSymbolScanner.SymbolKind kind, String name, String returnType,
            List<HLnbSymbolScanner.Param> params, int anchor) {
        String lhs = name + "(" + formatParams(params) + ")";
        add(items, seen, new HLnbCompletionItem(
                name,
                name + "(",
                "02_method:" + name,
                lhs,
                returnType,
                "fun " + lhs + (returnType == null || returnType.isEmpty() ? "" : " : " + returnType),
                HLnbCompletionItem.Kind.METHOD,
                anchor));
    }

    private static String resolveReceiverType(String receiver, HLnbSymbolScanner.ScanResult scan, int caret) {
        if ("this".equals(receiver) || "super".equals(receiver)) {
            HLnbSymbolScanner.TypeDecl owner = scan.enclosingType(caret);
            return owner == null ? "" : owner.name;
        }
        HLnbSymbolScanner.Symbol symbol = scan.findVisibleSymbol(receiver, caret);
        if (symbol != null) {
            if (symbol.kind == HLnbSymbolScanner.SymbolKind.METHOD) {
                return symbol.returnType;
            }
            if (symbol.kind == HLnbSymbolScanner.SymbolKind.TYPE) {
                return symbol.name;
            }
            return symbol.typeName;
        }
        if (scan.findType(receiver) != null) {
            return receiver;
        }
        return receiver;
    }

    private static HIndexedClass resolveIndexedType(String rawType, HLnbSymbolScanner.ScanResult scan,
            HLnbProjectState state) {
        if (rawType == null) {
            return null;
        }
        String simple = HLnbSymbolScanner.simpleName(rawType);
        if (simple.isEmpty() || PRIMITIVES.contains(simple) || "var".equals(simple) || "val".equals(simple)) {
            return null;
        }
        Set<String> candidates = new LinkedHashSet<>();
        if (rawType.contains(".")) {
            candidates.add(rawType);
        }
        String direct = scan.directImports.get(simple);
        if (direct != null) {
            candidates.add(direct);
        }
        candidates.add("java.lang." + simple);
        if (!scan.packageName.isEmpty()) {
            candidates.add(scan.packageName + "." + simple);
        }
        for (String pkg : scan.wildcardImports) {
            candidates.add(pkg + "." + simple);
        }
        for (String candidate : candidates) {
            try {
                HIndexedClass type = state.indexer().searchType(candidate);
                if (type != null) {
                    return type;
                }
            } catch (Throwable ignored) {
                // continue with next candidate
            }
        }
        try {
            for (HIndexedClass type : state.indexer().searchTypes(
                    new JIndexQuery().whereEq("simpleName", simple))) {
                if (type != null && simple.equals(type.getSimpleName())) {
                    return type;
                }
            }
        } catch (Throwable ignored) {
            // best effort
        }
        return null;
    }

    private static boolean isPublic(AnnInfo[] annotations) {
        if (annotations == null) {
            return false;
        }
        boolean isPublic = false;
        for (AnnInfo a : annotations) {
            if (a == null || a.getName() == null) {
                continue;
            }
            String name = a.getName();
            if ("private".equals(name) || "protected".equals(name)
                    || "synthetic".equals(name) || "bridge".equals(name)) {
                return false;
            }
            if ("public".equals(name)) {
                isPublic = true;
            }
        }
        return isPublic;
    }

    private static boolean hasModifier(AnnInfo[] annotations, String modifier) {
        if (annotations == null) {
            return false;
        }
        for (AnnInfo a : annotations) {
            if (a != null && modifier.equals(a.getName())) {
                return true;
            }
        }
        return false;
    }

    private static void add(List<HLnbCompletionItem> items, Set<String> seen, HLnbCompletionItem item) {
        if (item == null || item.name == null || item.name.isEmpty()) {
            return;
        }
        if (seen.add(item.key())) {
            items.add(item);
        }
    }

    private static List<String> loadKeywords() {
        TreeSet<String> result = new TreeSet<>();
        try {
            net.thevpc.jeep.JTokenizer tokenizer = HadraLanguageSingleton.HADRA_LANGUAGE.tokens()
                    .of(new net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader(new java.io.StringReader("")));
            for (net.thevpc.jeep.core.tokens.JTokenDef def : tokenizer.getTokenDefinitions()) {
                if (def != null && def.ttype == JTokenType.TT_KEYWORD && def.imageLayout != null) {
                    String keyword = def.imageLayout.trim();
                    if (!keyword.isEmpty() && keyword.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                        result.add(keyword);
                    }
                }
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to load keywords from Hadra tokenizer", ex);
        }
        result.addAll(Arrays.asList("var", "val", "fun", "class", "interface", "return", "true", "false", "null"));
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    private static List<StdlibFunction> loadStdlibFunctions() {
        List<StdlibFunction> result = new ArrayList<>();
        try {
            Class<?> cls = Class.forName("net.hl.lang.HDefaults");
            for (Method method : cls.getMethods()) {
                if (!Modifier.isPublic(method.getModifiers())
                        || !Modifier.isStatic(method.getModifiers())
                        || method.getDeclaringClass() != cls
                        || method.isSynthetic()
                        || method.getName().startsWith("_")) {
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
                String returnType = method.getReturnType().getSimpleName();
                String lhs = method.getName() + "(" + params + ")";
                result.add(new StdlibFunction(method.getName(), lhs,
                        "void".equals(returnType) ? "" : returnType));
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to reflect Hadra stdlib functions", ex);
        }
        return Collections.unmodifiableList(result);
    }

    private static final class StdlibFunction {
        final String name;
        final String lhs;
        final String returnType;

        StdlibFunction(String name, String lhs, String returnType) {
            this.name = name;
            this.lhs = lhs;
            this.returnType = returnType;
        }
    }
}
