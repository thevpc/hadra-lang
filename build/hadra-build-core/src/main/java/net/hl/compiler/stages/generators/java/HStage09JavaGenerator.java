package net.hl.compiler.stages.generators.java;

import net.hl.compiler.ast.*;
import net.hl.compiler.ast.extra.HXInvokableCall;
import net.hl.compiler.ast.extra.HXNew;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.elements.*;
import net.hl.compiler.core.invokables.*;
import net.hl.compiler.utils.HNodeUtils;
import net.hl.compiler.utils.HSharedUtils;
import net.hl.compiler.utils.HTypeUtils;
import net.hl.lang.IntRange;
import net.hl.lang.ext.HHelpers;
import net.hl.lang.ext.HJavaDefaultOperators;
import net.thevpc.jeep.*;
import net.thevpc.jeep.core.eval.JEvaluableNode;
import net.thevpc.jeep.core.eval.JEvaluableValue;
import net.thevpc.jeep.impl.CastJConverter;
import net.thevpc.jeep.impl.eval.JEvaluableConverter;
import net.thevpc.jeep.impl.functions.*;
import net.thevpc.jeep.source.JTextSource;
import net.thevpc.jeep.util.JStringUtils;
import net.thevpc.jeep.util.JTokenUtils;
import net.thevpc.jeep.util.JTypeUtils;
import net.thevpc.jeep.util.JeepUtils;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import net.hl.compiler.HL;
import net.hl.compiler.core.HTask;
import net.hl.compiler.stages.AbstractHStage;
import net.hl.compiler.utils.HFileUtils;
import net.thevpc.nuts.util.NBlankable;

public class HStage09JavaGenerator extends AbstractHStage {

    private static final Logger LOG = Logger.getLogger(HStage09JavaGenerator.class.getName());
    int counter = 0;
    private boolean staticStdImportExtensions = true;
    private boolean staticStdDefaults = true;

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.JAVA};
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        // the Java is generated whenever it is asked for: `JAVA` alone writes the files (a Maven build compiles them itself)
        return options.containsAllTasks(HTask.JAVA);
    }

    public static String indent(StringPrec str) {
        return indent(str.toString());
    }

    public static String beforeClass() {
        return "\n";
    }

    public static String beforeMethod() {
        return "\n";
    }

    public static String indent(String str) {
        return JeepUtils.indent("    ", str);
    }

    @Override
    public void processProject(HProject project, HOptions options) {
        File folder=HFileUtils.getPath(
                HFileUtils.coalesce(options.getJavaFolder(),"hl/generated-java"),
                Paths.get(HFileUtils.coalesce(options.getTargetFolder(),"target"))
        ).toFile();
        HJavaContextHelper jn = HJavaContextHelper.of(project);
        HGenGlobalContext globalContext = new HGenGlobalContext(project);
        inlineDeclarations.clear();
        indexInlineDeclarations(jn.getMetaPackage());
        for (HNDeclareType t : jn.getTopLevelTypes()) {
            indexInlineDeclarations(t);
        }
        Set<String> sources = new LinkedHashSet<>();
        for (JTextSource sourceNode : jn.getMetaPackageSources()) {
            sources.add(sourceNode.name());
        }
        generateClassFile(jn.getMetaPackage(), folder, sources.toArray(new String[0]), globalContext, project, true);
        for (HNDeclareType classDeclaration : jn.getTopLevelTypes()) {
            generateClassFile(classDeclaration, folder, new String[]{HSharedUtils.getSourceName(classDeclaration)}, globalContext, project, false);
        }
    }

    protected void processCompilationUnit(HNBlock compilationUnitNode, File folder, String[] sources, HGenGlobalContext globalContext, HProject project, boolean metaPackageType) {
        for (JNode childrenNode : compilationUnitNode.getChildrenNodes()) {
            if (childrenNode != null) {
                if (childrenNode instanceof HNDeclareType) {
                    generateClassFile((HNDeclareType) childrenNode, folder,
                            new String[]{HSharedUtils.getSourceName(childrenNode)}, globalContext, project, false);
                } else {
                    throw new JShouldNeverHappenException();
                }
            }
        }
    }

    protected void generateClassFile(HNDeclareType classDeclaration, File folder, String[] sources, HGenGlobalContext globalContext, HProject program, boolean metaPackageType) {
        String ns = classDeclaration.getFullPackage();
        String name = classDeclaration.getName();
        StringBuilder relativePath = new StringBuilder();
        if (!NBlankable.isBlank(ns)) {
            if (relativePath.length() > 0 && relativePath.charAt(relativePath.length() - 1) != File.separatorChar) {
                relativePath.append(File.separatorChar);
            }
            relativePath.append(ns.replace('.', File.separatorChar));
        }
        if (relativePath.length() > 0 && relativePath.charAt(relativePath.length() - 1) != File.separatorChar) {
            relativePath.append(File.separatorChar);
        }
        relativePath.append(name);
        relativePath.append(".java");
        File file = new File(folder, relativePath.toString());
        HJavaContextHelper jn = HJavaContextHelper.of(program);
        jn.getJavaFiles().add(file.getPath());
        try {
            HGenCompilationUnitContext cuctx = new HGenCompilationUnitContext(globalContext, program.languageContext().types());
            cuctx.setCurrentType(classDeclaration.getjType());
            cuctx.setModuleClass(metaPackageType);
            analyzeBoxedLocals(classDeclaration);
            collectLocalTypes(classDeclaration, false, cuctx);
            StringPrec s = onDeclareType(classDeclaration, cuctx, new JNodePath());
            StringBuilder fileString = new StringBuilder();
            fileString.append(HJavaHelper.commentsCartridge(Arrays.asList(sources)));
            if (ns != null && ns.length() > 0) {
                fileString.append("package ").append(ns).append(";").append("\n");
            }
            for (String value : cuctx.imports()) {
                fileString.append("import ").append(value).append(";\n");
            }
            for (String value : cuctx.staticImports()) {
                fileString.append("import static ").append(value).append(";\n");
            }
            fileString.append(s);
            if (file.getParentFile() != null && !file.getParentFile().isDirectory()) {
                file.getParentFile().mkdirs();
            }
            LOG.log(Level.FINE, "cenerate {0}", file.getCanonicalPath());
            Files.write(file.toPath(), fileString.toString().getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public StringPrec nodeToStatementString(HNode node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringPrec s0 = nodeToString(node, cuctx, path);
        String s = s0.str;
        // a statement ending with a brace is a block form (if, while, ...), except an assignment, whose
        // right side can itself end with one: `a = new int[]{1,2}`
        if ((s.endsWith("}") && node.id() != HNNodeId.H_ASSIGN) || s.endsWith(";")) {
            return s0;
        }
        return new StringPrec(s + ";");
    }

    public StringPrec nodeToString(HNode node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringPrec s = nodeToString0(node, cuctx, path);
        if (node != null && node.getElement() != null && node.getElement().getConvertInvokable() != null) {
            return applyImplicitConversion(node.getElement().getConvertInvokable(), s, cuctx, path);
        }
        return s;
    }

    /**
     * The resolver records the conversion an assignment needs (a boxed array literal to a primitive
     * array, ...) on the right-hand node; without applying it here the Java would assign the
     * unconverted value, which javac may accept or reject depending on the types.
     */
    private StringPrec applyImplicitConversion(JInvokable conv, StringPrec value, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (conv instanceof JInvokableFromConverter) {
            try {
                return Convert_ToString(((JInvokableFromConverter) conv).getConverter(), value, cuctx, path);
            } catch (IllegalArgumentException unsupported) {
                return value;
            }
        }
        if (conv instanceof JMethodInvocationFunction) {
            conv = ((JMethodInvocationFunction) conv).getMethod();
        }
        if (conv instanceof JMethod) {
            JMethod m = (JMethod) conv;
            return new StringPrec(cuctx.nameWithImports(m.getDeclaringType()) + "." + m.getName() + "(" + value + ")");
        }
        if (conv instanceof JConstructor) {
            return new StringPrec("new " + cuctx.nameWithImports(((JConstructor) conv).getDeclaringType()) + "(" + value + ")");
        }
        return value;
    }

    private StringPrec nodeToString0(HNode node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node == null) {
            return new StringPrec("null");
        }
        switch (node.id()) {
            case H_DECLARE_TYPE:
                return onDeclareType((HNDeclareType) node, cuctx, path);
            case H_BLOCK:
                return onBlock((HNBlock) node, cuctx, false, false, false, path);
            case H_DECLARE_IDENTIFIER:
                return onDeclareIdentifier((HNDeclareIdentifier) node, cuctx, path);
            case H_DECLARE_INVOKABLE:
                return onDeclareInvokable((HNDeclareInvokable) node, cuctx, path);
            case H_LITERAL:
                return onLiteral((HNLiteral) node, cuctx, path);
            case H_LITERAL_DEFAULT:
                return onLiteralDefault((HNLiteralDefault) node, cuctx, path);
            case H_ASSIGN:
                return onAssign((HNAssign) node, cuctx, path);
            case H_THIS:
                return JNodeHThis_ToString((HNThis) node, cuctx, path);
            case H_SUPER:
                return onSuper((HNSuper) node, cuctx, path);
            case H_OBJECT_NEW:
                return onObjectNew((HNObjectNew) node, cuctx, path);
            case H_ANONYMOUS_NEW:
                return onAnonymousNew((HNAnonymousNew) node, cuctx, path);
            case H_ARRAY_NEW:
                return onArrayNew((HNArrayNew) node, cuctx, path);
            case H_LAMBDA_EXPR:
                return onLambdaExpression((HNLambdaExpression) node, cuctx, path);
            case H_TUPLE:
                return onTuple((HNTuple) node, cuctx, path);
            case H_IF:
                return JNodeHIf_ToString((HNIf) node, cuctx, path);
            case H_WHILE:
                return withLeapLabel(node, onWhile((HNWhile) node, cuctx, path));
            case H_FOR:
                return withLeapLabel(node, onFor((HNFor) node, cuctx, path));
            case H_BREAK:
                return onBreak((HNBreak) node, cuctx, path);
            case H_CONTINUE:
                return onContinue((HNContinue) node, cuctx, path);
            case H_DOT_CLASS: {
                HNDotClass dc = (HNDotClass) node;
                return new StringPrec(onTypeToken(dc.getTypeRefName(), cuctx, path).toString() + ".class");
            }
            case H_DOT_THIS:
                return onDotThis((HNDotThis) node, cuctx, path);
            case H_SWITCH:
                return onSwitch((HNSwitch) node, cuctx, path);
            case H_RETURN:
                return onReturn((HNReturn) node, cuctx, path);
            case H_IDENTIFIER:
                return JNodeHIdentifier_ToString((HNIdentifier) node, cuctx, path);
            case H_CAST:
                return JNodeHCast_ToString((HNCast) node, cuctx, path);
            case H_TYPE_TOKEN:
                return onTypeToken((HNTypeToken) node, cuctx, path);
            case H_IS:
                return onIs((HNIs) node, cuctx, path);
            case H_OP_DOT:
                return onOpDot((HNOpDot) node, cuctx, path);
            case H_PARS_POSTFIX:
                return onParsPostfix((HNParsPostfix) node, cuctx, path);
            case H_PARS:
                return onPars((HNPars) node, cuctx, path);
            case H_BRACKETS_POSTFIX:
                return onBracketsPostfix((HNBracketsPostfix) node, cuctx, path);
            case H_BRACKETS:
                return onBrackets((HNBrackets) node, cuctx, path);
//            case "HNField":
//                return JNodeHField_ToString((HNField) node, cuctx, path);
//            case "JNodeRaw":
//                return JNodeRaw_ToString((JNodeRaw) node, cuctx, path);
//            case "JNodeHOpClass":
//                return JNodeHOpClass_ToString((HNDotClass) node, cuctx, path);
            case H_OP_UNARY:
                return onOpUnaryCall((HNOpUnaryCall) node, cuctx, path);
            case H_OP_BINARY:
                return onOpBinaryCall((HNOpBinaryCall) node, cuctx, path);
            case X_INVOKABLE_CALL:
                return onInvokableCall((HXInvokableCall) node, cuctx, path);
            case H_TRY_CATCH:
                return onTryCatch((HNTryCatch) node, cuctx, path);
            case H_CATCH:
                return onCatch((HNTryCatch.CatchBranch) node, cuctx, path);
            case H_DECLARE_TOKEN_IDENTIFIER:
                return onDeclareTokenIdentifier((HNDeclareTokenIdentifier) node, cuctx, path);
            case H_DECLARE_TOKEN_LIST:
                return onDeclareTokenList((HNDeclareTokenList) node, cuctx, path);
            case X_NEW:
                return onNew((HXNew) node, cuctx, path);
            case H_THROW:
                return onThrow((HNThrow) node, cuctx, path);
            case H_ANNOTATION:
                return onAnnotationCall((HNAnnotationCall) node, cuctx, path);
//            case "HNOpCoalesce":
//                return JNodeHApplyWhenExistsOperator_ToString((HNOpCoalesce) node, cuctx, path);
//            case "HNArrayCall":
//                return JNodeHArrayGet_ToString((HNArrayCall) node, cuctx, path);
//            case "HXInvokableCall":
//                return JNodeFunctionCall_ToString((HXInvokableCall) node, cuctx, path);
//            case "HNVar":
//                return JNodeHVar_ToString((HNVar) node, cuctx, path);
//            case "JNodeHAssignStaticField":
//                return JNodeHAssignStaticField_ToString((JNodeHAssignStaticField) node, cuctx);
        }
        throw new IllegalArgumentException("Unsupported Java String for " + node.getClass().getSimpleName());
    }

    private final java.util.ArrayDeque<String> yieldTargets = new java.util.ArrayDeque<>();

    private StringPrec onThrow(HNThrow node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.isYield()) {
            if (yieldTargets.isEmpty()) {
                throw new JShouldNeverHappenException("yield outside a for expression");
            }
            if (node.isSplice()) {
                return new StringPrec("net.hl.lang.HDefaults.appendAll(" + yieldTargets.peek() + ", "
                        + nodeToString(node.getExceptionInstance(), cuctx, path) + ")");
            }
            return new StringPrec(yieldTargets.peek() + ".add(" + nodeToString(node.getExceptionInstance(), cuctx, path) + ")");
        }
        return new StringPrec(
                "throw " + nodeToString(node.getExceptionInstance(), cuctx, path)
        );
    }

    private StringPrec onNew(HXNew node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append("new ");
        sb.append(nodeToString(node.getBase(), cuctx, path));
        if (node.getBase() instanceof HNTypeToken) {
            JType created = ((HNTypeToken) node.getBase()).getTypeVal();
            if (created != null && !created.isParametrizedType() && !created.isArray() && created.getTypeParameters().length > 0) {
                sb.append("<>");
            }
        }
        sb.append("(");
        HNode[] arguments = node.getArgs();
        for (int i = 0; i < arguments.length; i++) {
            HNode argument = arguments[i];
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(nodeToString(argument, cuctx, path));
        }
        sb.append(")");
        return new StringPrec(sb);
    }

    private StringPrec onDeclareTokenList(HNDeclareTokenList node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < node.getItems().length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(nodeToString(node.getItems()[i], cuctx, path.append(node)));
        }
        return new StringPrec(sb);
    }

    private StringPrec onDeclareTokenIdentifier(HNDeclareTokenIdentifier node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(inlName(node.getName()));
    }

    private StringPrec onCatch(HNTryCatch.CatchBranch node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append("catch(");
        HNTypeToken[] exceptionTypes = node.getExceptionTypes();
        for (int i = 0, exceptionTypesLength = exceptionTypes.length; i < exceptionTypesLength; i++) {
            HNTypeToken exceptionType = exceptionTypes[i];
            if (i > 0) {
                sb.append("|");
            }
            sb.append(nodeToString(exceptionType, cuctx, path));
        }
        sb.append(" ");
        sb.append(nodeToString(node.getIdentifier(), cuctx, path));
        sb.append(")");
        sb.append(nodeToString(node.getDoNode(), cuctx, path));
        return new StringPrec(sb);
    }

    private StringPrec onTryCatch(HNTryCatch node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.isExpressionMode() && node.getElement() != null && node.getElement().getType() != null
                && !JTypeUtils.isVoid(node.getElement().getType())) {
            String declType = cuctx.nameWithImports(node.getElement().getType().boxed());
            String[] expansion = tryExpansion(node, declType, cuctx, path);
            return new StringPrec("((java.util.function.Supplier<" + declType + ">)(() -> {\n"
                    + expansion[0] + "return " + expansion[1] + ";\n})).get()");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("try");
        if (node.getResourceHook() != null) {
            // not an AutoCloseable: `{ using(init, r -> body) }` or its inline expansion, inside the same catch/finally
            HNDeclareIdentifier r = (HNDeclareIdentifier) ((HNPars) node.getResource()).getItems()[0];
            String var = ((HNDeclareTokenIdentifier) r.getIdentifierToken()).getName();
            String type = cuctx.nameWithImports(r.getIdentifierType());
            String init = nodeToString((HNode) r.getInitValue(), cuctx, path).toString();
            String body = asBlock(nodeToStatementString(node.getBody(), cuctx, path).toString());
            net.thevpc.jeep.JMethod hook = node.getResourceHook();
            HNDeclareInvokable decl = inlineDeclarations.get(hook);
            String run = null;
            if (decl != null && decl.getArguments().size() == 2) {
                pendingConsumers = new HashMap<>();
                pendingConsumers.put(nameOf(decl.getArguments().get(1)), new String[]{type, var});
                run = expandInline(decl, new String[]{init, null}, new String[]{null, body}, cuctx, path);
                pendingConsumers = null;
            }
            if (run == null) {
                run = cuctx.nameWithImports(hook.getDeclaringType()) + "." + hook.getName() + "(" + init + ", (" + var + ") -> " + body + ");";
            }
            if (node.getCatches().length == 0 && node.getFinallyBranch() == null) {
                return new StringPrec("{\n" + run + "\n}");// Java wants a catch or a finally after `try`
            }
            sb.append("{\n").append(run).append("\n}");
        } else {
            if (node.getResource() != null) {
                sb.append("(");
                StringBuilder res = new StringBuilder();
                for (HNode item : ((HNPars) node.getResource()).getItems()) {
                    String t = nodeToString(item, cuctx, path).toString().trim();
                    while (t.endsWith(";")) {
                        t = t.substring(0, t.length() - 1).trim();
                    }
                    res.append(res.length() > 0 ? "; " : "").append(t);
                }
                sb.append(res).append(")");
            }
            sb.append(nodeToString(node.getBody(), cuctx, path));
        }
        for (HNTryCatch.CatchBranch aCatch : node.getCatches()) {
            sb.append(nodeToString(aCatch, cuctx, path));
        }
        if (node.getFinallyBranch() != null) {
            sb.append(" finally ");
            sb.append(nodeToString(node.getFinallyBranch(), cuctx, path));
        }
        return new StringPrec(sb);
    }

    private StringPrec onIs(HNIs node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(nodeToString(node.getBase(), cuctx, path)
                //always box type in instanceof and de-generify it
                + " instanceof " + cuctx.nameWithImports(node.getIdentifierType().boxed().getRawType())
                // `o is String s`: Java's pattern binding, whose flow rules are the ones the language promises
                + (node.getIdentifierToken() == null ? "" : " " + HNodeUtils.flattenNames(node.getIdentifierToken())[0]));
    }

    private StringPrec onTypeToken(HNTypeToken node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(
                cuctx.nameWithImports(node.getTypeVal())
        );
    }

    private StringPrec JNodeHCast_ToString(HNCast node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(
                "(("
                + nodeToString(node.getTypeNode(), cuctx, path)
                + ")"
                + "(" + nodeToString(node.getBase(), cuctx, path) + "))"
        );
    }

    // ---- inline definitions (SPEC §9.6, strategy "inline") ---------------------------------------------------------
    //
    // A function marked @inline is not called: its body is expanded where it is used. Its lazy parameters (Runnable/Supplier)
    // are replaced by the caller's code, generated in the caller's own scope, so `break`, `continue`, `return` and assignments
    // to the caller's locals inside a branch mean exactly what they say; the definition's own `return` leaves the expansion.

    private static final class InlineContext {
        String label;
        /** value form: where the definition's `return x` leaves its result (null for the statement form) */
        String resultVar;
        final Map<String, String> values = new HashMap<>();
        final Map<String, String> lazy = new HashMap<>();
        /** locals declared by the definition's body, renamed so they cannot capture or shadow the caller's names */
        final Map<String, String> renames = new HashMap<>();
        /** Consumer parameters: name -> {java type, loop variable} ; `body.accept(e)` runs the caller's loop body with the variable bound to e */
        final Map<String, String[]> consumers = new HashMap<>();
    }

    private Map<String, String[]> pendingConsumers;

    private String inlName(String n) {
        InlineContext c = inlineStack.peek();
        String r = c == null ? null : c.renames.get(n);
        return r == null ? n : r;
    }

    private static void collectLocals(JNode node, java.util.Set<String> out) {
        if (node == null) {
            return;
        }
        if (node instanceof HNDeclareTokenIdentifier) {
            out.add(((HNDeclareTokenIdentifier) node).getName());
        }
        for (JNode c : node.getChildrenNodes()) {
            collectLocals(c, out);
        }
    }

    private final Map<JInvokable, HNDeclareInvokable> inlineDeclarations = new HashMap<>();
    private final Deque<InlineContext> inlineStack = new ArrayDeque<>();
    private int inlineCounter;

    private void indexInlineDeclarations(JNode node) {
        if (node == null) {
            return;
        }
        if (node instanceof HNDeclareInvokable) {
            HNDeclareInvokable d = (HNDeclareInvokable) node;
            if (d.getInvokable() != null && isInline(d)) {
                inlineDeclarations.put(d.getInvokable(), d);
            }
        }
        for (JNode child : node.getChildrenNodes()) {
            indexInlineDeclarations(child);
        }
    }

    private static boolean isInline(HNode node) {
        for (HNAnnotationCall a : node.getAnnotations()) {
            if (a.getName() instanceof HNTypeToken) {
                String n = ((HNTypeToken) a.getName()).getTypenameOrVar().name();
                if ("inline".equals(n) || "construct".equals(n)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String nameOf(HNDeclareIdentifier arg) {
        return HNodeUtils.flattenNames(arg.getIdentifierToken())[0];
    }

    private static boolean isLazyType(HNDeclareIdentifier param) {
        return isRunnable(param) || isSupplier(param);
    }

    private static boolean isRunnable(HNDeclareIdentifier param) {
        return param.getIdentifierType() != null && "java.lang.Runnable".equals(param.getIdentifierType().getName());
    }

    private static boolean isSupplier(HNDeclareIdentifier param) {
        return param.getIdentifierType() != null && param.getIdentifierType().getRawType() != null
                && "java.util.function.Supplier".equals(param.getIdentifierType().getRawType().getName());
    }

    /**
     * Expands an @inline definition with the code of its arguments. For each parameter exactly one of {@code values[i]} (an
     * expression, evaluated once, in order, into a temporary) and {@code lazy[i]} (statements, expanded wherever the body runs the
     * parameter) is set. Null when the definition cannot be expanded (no body block, arity mismatch).
     */
    private String expandInline(HNDeclareInvokable decl, String[] values, String[] lazy, HGenCompilationUnitContext cuctx, JNodePath path) {
        return expandInline(decl, values, lazy, null, cuctx, path);
    }

    private String expandInline(HNDeclareInvokable decl, String[] values, String[] lazy, String resultVar, HGenCompilationUnitContext cuctx, JNodePath path) {
        List<HNDeclareIdentifier> params = decl.getArguments();
        if (!(decl.getBody() instanceof HNBlock) || params.size() != values.length) {
            return null;
        }
        int id = ++inlineCounter;
        InlineContext ctx = new InlineContext();
        if (pendingConsumers != null) {
            ctx.consumers.putAll(pendingConsumers);
            pendingConsumers = null;
        }
        ctx.label = "$inline" + id;
        ctx.resultVar = resultVar;
        StringBuilder prelude = new StringBuilder();
        for (int i = 0; i < params.size(); i++) {
            String name = nameOf(params.get(i));
            if (lazy[i] != null) {
                ctx.lazy.put(name, lazy[i]);
            } else {
                String tmp = "$a" + id + "_" + name;
                prelude.append(cuctx.nameWithImports(params.get(i).getIdentifierType())).append(" ").append(tmp)
                        .append(" = ").append(values[i]).append(";\n");
                ctx.values.put(name, tmp);
            }
        }
        java.util.Set<String> locals = new java.util.LinkedHashSet<>();
        collectLocals(decl.getBody(), locals);
        for (String l : locals) {
            if (!ctx.values.containsKey(l) && !ctx.lazy.containsKey(l)) {
                ctx.renames.put(l, l + "$" + id);
            }
        }
        String body;
        inlineStack.push(ctx);
        try {
            body = onBlock((HNBlock) decl.getBody(), cuctx, false, false, false, path).toString();
        } finally {
            inlineStack.pop();
        }
        return "{ " + prelude + ctx.label + ": " + body + "\n}";
    }

    /** the expansion of an @inline `ifElse(T c, Runnable then, Runnable otherwise)` for a statement, or null when it cannot be expanded */
    private String inlineStatementHook(net.thevpc.jeep.JMethod hook, String cond, String then, String otherwise,
                                       HGenCompilationUnitContext cuctx, JNodePath path) {
        HNDeclareInvokable decl = inlineDeclarations.get(hook);
        if (decl == null || decl.getArguments().size() != 3) {
            return null;
        }
        return expandInline(decl, new String[]{cond, null, null}, new String[]{null, then, otherwise}, cuctx, path);
    }

    private static String defaultValueOf(String javaType) {
        switch (javaType) {
            case "boolean": return "false";
            case "char": return "'\\0'";
            case "byte": case "short": case "int": case "long": case "float": case "double": return "0";
            default: return "null";
        }
    }

    /**
     * A value-producing construct that is the whole right-hand side of a local declaration or an assignment: expanded in
     * place into statements before it, leaving its result in a variable. {@code {pre, resultVar}}, or null when it stays an
     * expression (then it is called with lambdas: no non-local exit there).
     */
    private String[] valueExpansion(HNode value, String targetJavaType, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (value instanceof HNFor && ((HNFor) value).isExpressionMode() && ((HNFor) value).isIteratorType()
                && value.getElement() != null && value.getElement().getType() != null
                && !JTypeUtils.isVoid(value.getElement().getType())) {
            return forExpansion((HNFor) value, targetJavaType, cuctx, path);
        }
        if (value instanceof HNSwitch && ((HNSwitch) value).isExpressionMode() && ((HNSwitch) value).getCaseHooks() == null
                && value.getElement() != null && value.getElement().getType() != null && !JTypeUtils.isVoid(value.getElement().getType())) {
            return switchValue((HNSwitch) value, targetJavaType, cuctx, path);
        }
        if (value instanceof HNTryCatch && ((HNTryCatch) value).isExpressionMode()
                && !JTypeUtils.isVoid(value.getElement().getType())) {
            return tryExpansion((HNTryCatch) value, targetJavaType, cuctx, path);
        }
        HNDeclareInvokable decl = null;
        String[] values = null;
        String[] lazy = null;
        if (value instanceof HNIf) {
            HNIf n = (HNIf) value;
            if (!n.isValueForm() || n.getHooks().isEmpty() || n.getHooks().get(0) == null || n.getBranches().isEmpty()) {
                return null;
            }
            decl = inlineDeclarations.get(n.getHooks().get(0));
            if (decl == null || decl.getArguments().size() != 3 || !isSupplier(decl.getArguments().get(1))
                    || !isSupplier(decl.getArguments().get(2))) {
                return null;
            }
            HNIf.WhenDoBranchNode b0 = n.getBranches().get(0);
            values = new String[]{nodeToString(b0.getWhenNode(), cuctx, path).toString(), null, null};
            lazy = new String[]{null, nodeToString(b0.getDoNode(), cuctx, path).toString(), ifWithHooks(n, 1, cuctx, path).toString()};
        } else if (value instanceof HXInvokableCall && ((HXInvokableCall) value).getBase() == null
                && ((HXInvokableCall) value).getInvokable() != null) {
            HXInvokableCall call = (HXInvokableCall) value;
            decl = inlineDeclarations.get(call.getInvokable());
            HNode[] args = call.getArgs();
            if (decl == null || decl.getReturnType() == null || "void".equals(decl.getReturnType().getName())
                    || decl.getArguments().size() != args.length) {
                return null;
            }
            values = new String[args.length];
            lazy = new String[args.length];
            for (int i = 0; i < args.length; i++) {
                HNDeclareIdentifier p = decl.getArguments().get(i);
                if (isSupplier(p)) {
                    // a value branch must be an expression: a block's `return` would be ambiguous with the construct's own
                    if (!(args[i] instanceof HNLambdaExpression) || !((HNLambdaExpression) args[i]).getArguments().isEmpty()
                            || !((HNLambdaExpression) args[i]).isImmediateBody()) {
                        return null;
                    }
                    lazy[i] = nodeToString(((HNLambdaExpression) args[i]).getBody(), cuctx, path).toString();
                } else if (isRunnable(p)) {
                    if (!(args[i] instanceof HNLambdaExpression) || !((HNLambdaExpression) args[i]).getArguments().isEmpty()) {
                        return null;
                    }
                    HNode body = ((HNLambdaExpression) args[i]).getBody();
                    lazy[i] = body instanceof HNBlock ? nodeToString(body, cuctx, path).toString()
                            : nodeToStatementString(body, cuctx, path).toString();
                } else {
                    values[i] = nodeToString(args[i], cuctx, path).toString();
                }
            }
        }
        if (decl == null) {
            return null;
        }
        String resultVar = "$r" + (inlineCounter + 1);
        String expanded = expandInline(decl, values, lazy, resultVar, cuctx, path);
        if (expanded == null) {
            return null;
        }
        return new String[]{targetJavaType + " " + resultVar + " = " + defaultValueOf(targetJavaType) + ";\n" + expanded, resultVar};
    }

    /**
     * `switch s { case A -> x; case 0..<10, 20 -> y; default -> z }` used as a value: the subject is evaluated once into a variable and each case is
     * tested in order (`==` for a constant, `contains` for a range, `equals` for an object), setting the result variable.
     */
    private String[] switchValue(HNSwitch sw, String targetJavaType, HGenCompilationUnitContext cuctx, JNodePath path) {
        String resultVar = "$r" + (++inlineCounter);
        String subject = "$s" + inlineCounter;
        JType subjectType = sw.getExpr().getElement().getType();
        StringBuilder sb = new StringBuilder();
        sb.append(targetJavaType).append(" ").append(resultVar).append(" = ").append(defaultValueOf(targetJavaType)).append(";\n");
        sb.append(cuctx.nameWithImports(subjectType)).append(" ").append(subject).append(" = ").append(nodeToString(sw.getExpr(), cuctx, path)).append(";\n");
        boolean first = true;
        if (sw.getSwitchType() != HNSwitch.SwitchType.CASE) {
            // `case is T v if g ->` / `if cond ->`: a flag keeps the first matching branch, bound variables live in their own block
            String matched = "$m" + inlineCounter;
            sb.append("boolean ").append(matched).append(" = false;\n");
            for (HNSwitch.SwitchBranch branch : sw.getCases()) {
                String[] v = valueParts(branch.getDoNode(), cuctx, path);
                sb.append(patternBranch(branch, subject, matched, v[0] + resultVar + " = " + v[1] + ";", cuctx, path));
            }
            if (sw.getElseNode() != null) {
                String[] v = valueParts(sw.getElseNode(), cuctx, path);
                sb.append("if(!").append(matched).append("){\n").append(v[0]).append(resultVar).append(" = ").append(v[1]).append(";\n}");
            }
            sb.append("\n");
            return new String[]{sb.toString(), resultVar};
        }
        for (HNSwitch.SwitchBranch branch : sw.getCases()) {
            if (!(branch instanceof HNSwitch.SwitchCase)) {
                throw new JShouldNeverHappenException("only `case v ->` is available in a switch expression");
            }
            HNSwitch.SwitchCase c = (HNSwitch.SwitchCase) branch;
            StringBuilder cond = new StringBuilder();
            for (int k = 0; k < c.getWhenNodes().size(); k++) {
                cond.append(k > 0 ? " || " : "").append(caseMatches(subject, subjectType, c.getWhenNodes().get(k), cuctx, path));
            }
            String[] v = valueParts(c.getDoNode(), cuctx, path);
            sb.append(first ? "if(" : " else if(").append(cond).append("){\n").append(v[0]).append(resultVar).append(" = ").append(v[1]).append(";\n}");
            first = false;
        }
        if (sw.getElseNode() != null) {
            String[] v = valueParts(sw.getElseNode(), cuctx, path);
            sb.append(first ? "{" : " else {").append("\n").append(v[0]).append(resultVar).append(" = ").append(v[1]).append(";\n}");
        }
        sb.append("\n");
        return new String[]{sb.toString(), resultVar};
    }

    /** one `is T v [if g]` or `if cond` branch of a pattern switch, guarded by the "already matched" flag */
    private String patternBranch(HNSwitch.SwitchBranch branch, String subject, String matched, String body,
                                 HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        if (branch instanceof HNSwitch.SwitchIf) {
            sb.append("if(!").append(matched).append(" && (").append(nodeToString(((HNSwitch.SwitchIf) branch).getWhenNode(), cuctx, path))
                    .append(")){ ").append(matched).append(" = true;\n").append(body).append("\n}\n");
            return sb.toString();
        }
        HNSwitch.SwitchIs is = (HNSwitch.SwitchIs) branch;
        StringBuilder cond = new StringBuilder();
        for (int k = 0; k < is.getWhenTypes().size(); k++) {
            JType t = is.getWhenTypes().get(k).getTypeVal();
            if (t == null || "null".equals(t.getName())) {
                cond.append(k > 0 ? " || " : "").append(subject).append(" == null");
            } else {
                cond.append(k > 0 ? " || " : "").append(subject).append(" instanceof ")
                        .append(cuctx.nameWithImports((t.getRawType() == null ? t : t.getRawType()).boxed()));
            }
        }
        sb.append("if(!").append(matched).append(" && (").append(cond).append(")){\n");
        if (is.getIdentifierToken() != null) {
            JType t = is.getWhenTypes().get(0).getTypeVal();
            String name = HNodeUtils.flattenNames(is.getIdentifierToken())[0];
            sb.append(cuctx.nameWithImports(t.boxed())).append(" ").append(name).append(" = (").append(cuctx.nameWithImports(t.boxed()))
                    .append(") ").append(subject).append(";\n");
        }
        if (is.getGuard() != null) {
            sb.append("if(").append(nodeToString(is.getGuard(), cuctx, path)).append("){ ").append(matched).append(" = true;\n").append(body).append("\n}\n");
        } else {
            sb.append(matched).append(" = true;\n").append(body).append("\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private String caseMatches(String subject, JType subjectType, HNode label, HGenCompilationUnitContext cuctx, JNodePath path) {
        JType lt = label.getElement() == null ? null : label.getElement().getType();
        if (lt != null && !"null".equals(lt.getName()) && cuctx.types().forName("net.hl.lang.IntRange").isAssignableFrom(lt)) {
            return "(" + nodeToString(label, cuctx, path) + ").contains(" + subject + ")";
        }
        if (lt != null && "java.util.regex.Pattern".equals(lt.getRawType() == null ? lt.getName() : lt.getRawType().getName())) {
            // `case p"[0-9]+" ->`: a regex pattern matches a string subject as a whole
            return subject + " != null && (" + nodeToString(label, cuctx, path) + ").matcher(" + subject + ").matches()";
        }
        if (label.getElement() instanceof HNElementField && ((HNElementField) label.getElement()).getField() != null
                && cuctx.types().forName("java.lang.Enum").isAssignableFrom(((HNElementField) label.getElement()).getField().getDeclaringType())) {
            return subject + " == " + cuctx.nameWithImports(((HNElementField) label.getElement()).getField().getDeclaringType()) + "."
                    + ((HNElementField) label.getElement()).getField().name();
        }
        if (subjectType != null && subjectType.isPrimitive()) {
            return subject + " == " + nodeToString(label, cuctx, path);
        }
        return "java.util.Objects.equals(" + subject + ", " + nodeToString(label, cuctx, path) + ")";
    }

    /** the statements before the value, then the value of a branch: `{ a; b }` is `a;` then the value `b` */
    private String[] valueParts(HNode n, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder pre = new StringBuilder();
        HNode last = n;
        if (n instanceof HNBlock && ((HNBlock) n).getStatements().size() > 0) {
            List<HNode> st = ((HNBlock) n).getStatements();
            for (int i = 0; i < st.size() - 1; i++) {
                String t = nodeToString(st.get(i), cuctx, path).toString().trim();
                pre.append(t.endsWith(";") || t.endsWith("}") ? t : t + ";").append("\n");
            }
            last = st.get(st.size() - 1);
        }
        if (last instanceof HNReturn && ((HNReturn) last).getExpr() != null) {
            // the transform wrapped the value of an expression-mode try in a return: the value is what it returns
            last = ((HNReturn) last).getExpr();
        }
        if (last instanceof HNThrow && ((HNThrow) last).isYield() && yieldTargets.isEmpty()) {
            // `case 2..6 -> { var s = "week"; yield s + "day"; }`: the yielded value is the value of the arm
            last = ((HNThrow) last).getExceptionInstance();
        }
        String v = nodeToString(last, cuctx, path).toString().trim();
        if (v.endsWith(";")) {
            v = v.substring(0, v.length() - 1);
        }
        return new String[]{pre.toString(), v};
    }

    /** `try e catch x` used as a value: the result variable is assigned by the body or by the catch that ran */
    private String[] tryExpansion(HNTryCatch t, String targetJavaType, HGenCompilationUnitContext cuctx, JNodePath path) {
        String resultVar = "$r" + (++inlineCounter);
        StringBuilder sb = new StringBuilder();
        sb.append(targetJavaType).append(" ").append(resultVar).append(" = ").append(defaultValueOf(targetJavaType)).append(";\n");
        sb.append("try");
        if (t.getResource() != null) {
            sb.append("(").append(nodeToString(t.getResource(), cuctx, path)).append(")");
        }
        String[] body = valueParts(t.getBody(), cuctx, path);
        sb.append("{\n").append(body[0]).append(resultVar).append(" = ").append(body[1]).append(";\n}");
        for (HNTryCatch.CatchBranch c : t.getCatches()) {
            sb.append("catch(");
            HNTypeToken[] types = c.getExceptionTypes();
            for (int i = 0; i < types.length; i++) {
                sb.append(i > 0 ? "|" : "").append(nodeToString(types[i], cuctx, path));
            }
            sb.append(" ").append(nodeToString(c.getIdentifier(), cuctx, path)).append("){\n");
            String[] d = valueParts(c.getDoNode(), cuctx, path);
            sb.append(d[0]).append(resultVar).append(" = ").append(d[1]).append(";\n}");
        }
        if (t.getFinallyBranch() != null) {
            sb.append(" finally ").append(nodeToString(t.getFinallyBranch(), cuctx, path));
        }
        sb.append("\n");
        return new String[]{sb.toString(), resultVar};
    }

    /** `for(x : xs) -> e` used as a value: a list filled by the loop(s) (the filter, when there is one, selects). */
    private String[] forExpansion(HNFor f, String targetJavaType, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (f.getInitExprs().isEmpty()) {
            return null;
        }
        if (f.getHook() != null) {
            return forHookExpansion(f, targetJavaType, cuctx, path);
        }
        for (HNode initExpr : f.getInitExprs()) {
            if (!(initExpr instanceof HNDeclareIdentifier)
                    || !(((HNDeclareIdentifier) initExpr).getIdentifierToken() instanceof HNDeclareTokenIdentifier)
                    || !(((HNDeclareIdentifier) initExpr).getInitValue() instanceof HNode)) {
                return null;
            }
        }
        String resultVar = "$r" + (++inlineCounter);
        String elementType = cuctx.nameWithImports(f.getElement().getType().getActualTypeArguments()[0]);
        StringBuilder sb = new StringBuilder();
        sb.append("java.util.List<").append(elementType).append("> ").append(resultVar).append(" = new java.util.ArrayList<>();\n");
        String add;
        if (f.getBody() instanceof HNBlock) {
            yieldTargets.push(resultVar);
            try {
                add = nodeToString(f.getBody(), cuctx, path).toString();
            } finally {
                yieldTargets.pop();
            }
        } else {
            add = resultVar + ".add(" + nodeToString(f.getBody(), cuctx, path) + ");";
        }
        String filter = f.getFilter() == null ? null : nodeToString(f.getFilter(), cuctx, path).toString();
        appendForValueLoops(sb, f.getInitExprs(), 0, add, filter, cuctx, path);
        return new String[]{sb.toString(), resultVar};
    }

    /** a value `for` over a user domain: the user's `forEach(domain, Consumer<E>)` fills the result list */
    private String[] forHookExpansion(HNFor f, String targetJavaType, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (f.getInitExprs().size() != 1 || !(f.getInitExprs().get(0) instanceof HNDeclareIdentifier)) {
            return null;
        }
        HNDeclareIdentifier init = (HNDeclareIdentifier) f.getInitExprs().get(0);
        if (!(init.getIdentifierToken() instanceof HNDeclareTokenIdentifier) || !(init.getInitValue() instanceof HNode)) {
            return null;
        }
        String resultVar = "$r" + (++inlineCounter);
        String elementType = cuctx.nameWithImports(f.getElement().getType().getActualTypeArguments()[0]);
        String declType = targetJavaType == null ? "java.util.List<" + elementType + ">" : targetJavaType;
        String domain = nodeToString((HNode) init.getInitValue(), cuctx, path).toString();
        String body;
        if (f.getBody() instanceof HNBlock) {
            yieldTargets.push(resultVar);
            try {
                body = nodeToString(f.getBody(), cuctx, path).toString();
            } finally {
                yieldTargets.pop();
            }
        } else {
            body = resultVar + ".add(" + nodeToString(f.getBody(), cuctx, path) + ");";
        }
        if (f.getFilter() != null) {
            body = "if(" + nodeToString(f.getFilter(), cuctx, path) + "){ " + body + " }";
        }
        net.thevpc.jeep.JMethod hook = f.getHook();
        String var = inlName(((HNDeclareTokenIdentifier) init.getIdentifierToken()).getName());
        String call = cuctx.nameWithImports(hook.getDeclaringType()) + "." + hook.getName()
                + "(" + domain + ", (" + var + ") -> { " + body + " });";
        String pre = declType + " " + resultVar + " = new java.util.ArrayList<>();\n" + call + "\n";
        return new String[]{pre, resultVar};
    }

    private void appendForValueLoops(StringBuilder sb, List<HNode> inits, int index, String add, String filter,
                                     HGenCompilationUnitContext cuctx, JNodePath path) {
        if (index >= inits.size()) {
            if (filter == null) {
                sb.append(add).append("\n");
            } else {
                sb.append("if(").append(filter).append("){ ").append(add).append(" }\n");
            }
            return;
        }
        HNDeclareIdentifier init = (HNDeclareIdentifier) inits.get(index);
        sb.append("for(").append(cuctx.nameWithImports(init.getIdentifierType())).append(" ")
                .append(inlName(((HNDeclareTokenIdentifier) init.getIdentifierToken()).getName())).append(" : ")
                .append(nodeToString((HNode) init.getInitValue(), cuctx, path)).append("){\n");
        appendForValueLoops(sb, inits, index + 1, add, filter, cuctx, path);
        sb.append("}\n");
    }

    private static boolean isLocalStatement(HNode node) {
        JNode p = node.getParentNode();
        return p instanceof HNBlock && (((HNBlock) p).getBlocType() == HNBlock.BlocType.LOCAL_BLOC
                || ((HNBlock) p).getBlocType() == HNBlock.BlocType.METHOD_BODY);
    }

    /**
     * A call of an @inline function whose lazy (Runnable) parameters are given lambdas: the construct form
     * {@code retry(3, () -> { ... })} (and the sugar over it). Null when the call is not expandable and stays a normal call.
     */
    private String inlineCall(JInvokable invokable, HNode[] args, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNDeclareInvokable decl = inlineDeclarations.get(invokable);
        if (decl == null || decl.getArguments().size() != args.length
                || decl.getReturnType() == null || !"void".equals(decl.getReturnType().getName())) {
            return null;
        }
        String[] values = new String[args.length];
        String[] lazy = new String[args.length];
        for (int i = 0; i < args.length; i++) {
            if (isSupplier(decl.getArguments().get(i))) {
                return null;
            }
            if (isLazyType(decl.getArguments().get(i))) {
                if (!(args[i] instanceof HNLambdaExpression) || !((HNLambdaExpression) args[i]).getArguments().isEmpty()) {
                    return null;
                }
                HNode body = ((HNLambdaExpression) args[i]).getBody();
                lazy[i] = body instanceof HNBlock ? nodeToString(body, cuctx, path).toString()
                        : nodeToStatementString(body, cuctx, path).toString();
            } else {
                values[i] = nodeToString(args[i], cuctx, path).toString();
            }
        }
        return expandInline(decl, values, lazy, cuctx, path);
    }

    /** local declarations a lambda or an anonymous class captures and something assigns: they live in a {@link net.hl.lang.Cell} cell */
    private final java.util.Set<HNode> boxedLocals = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private void analyzeBoxedLocals(HNode root) {
        java.util.Set<HNode> captured = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Set<HNode> assigned = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        java.util.Map<HNode, List<HNode>> uses = new java.util.IdentityHashMap<>();
        walkForBoxing(root, new ArrayList<>(), captured, assigned, uses);
        for (HNode d : captured) {
            if (assigned.contains(d)) {
                boxedLocals.add(d);
                boxedUses.addAll(uses.getOrDefault(d, java.util.Collections.emptyList()));
            }
        }
    }

    private final java.util.Set<HNode> boxedUses = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private final java.util.Set<HNode> localTypeDecls = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private void collectLocalTypes(HNode node, boolean insideCode, HGenCompilationUnitContext cuctx) {
        boolean inside = insideCode;
        if (node instanceof HNDeclareType && insideCode && !(node.getParentNode() instanceof HNAnonymousNew)) {
            HNDeclareType d = (HNDeclareType) node;
            localTypeDecls.add(d);
            if (d.getjType() != null) {
                cuctx.addLocalType(d.getjType().getName(), d.getName());
            }
        }
        if (node instanceof HNDeclareInvokable || node instanceof HNLambdaExpression) {
            inside = true;
        }
        for (JNode c : node.getChildrenNodes()) {
            if (c instanceof HNode) {
                collectLocalTypes((HNode) c, inside, cuctx);
            }
        }
    }

    private void walkForBoxing(HNode node, List<HNode> ancestors, java.util.Set<HNode> captured, java.util.Set<HNode> assigned, java.util.Map<HNode, List<HNode>> uses) {
        if (node instanceof HNIdentifier && node.getElement() instanceof net.hl.compiler.core.elements.HNElementLocalVar) {
            String name = ((HNIdentifier) node).getName();
            boolean crossed = false;
            HNode child = node;
            for (int i = ancestors.size() - 1; i >= 0; i--) {
                HNode a = ancestors.get(i);
                if (a instanceof HNBlock) {
                    HNDeclareIdentifier found = null;
                    for (HNode st : ((HNBlock) a).getStatements()) {
                        if (st == child) {
                            break;
                        }
                        if (st instanceof HNDeclareIdentifier && java.util.Arrays.asList(HNodeUtils.flattenNames(((HNDeclareIdentifier) st).getIdentifierToken())).contains(name)) {
                            found = (HNDeclareIdentifier) st;
                        }
                    }
                    if (found != null) {
                        uses.computeIfAbsent(found, k -> new ArrayList<>()).add(node);
                        if (crossed) {
                            captured.add(found);
                        }
                        HNode parent = ancestors.get(ancestors.size() - 1);
                        if (isAssignmentTarget(parent, node)) {
                            assigned.add(found);
                        }
                        break;
                    }
                } else if (a instanceof HNLambdaExpression || a instanceof HNAnonymousNew) {
                    if (a instanceof HNLambdaExpression) {
                        boolean own = false;
                        for (HNDeclareIdentifier arg : ((HNLambdaExpression) a).getArguments()) {
                            own |= java.util.Arrays.asList(HNodeUtils.flattenNames(arg.getIdentifierToken())).contains(name);
                        }
                        if (own) {
                            break;
                        }
                    }
                    crossed = true;
                } else if (a instanceof HNDeclareInvokable && ((HNDeclareInvokable) a).getArguments() != null
                        && ((HNDeclareInvokable) a).getArguments().stream().anyMatch(x -> java.util.Arrays.asList(HNodeUtils.flattenNames(x.getIdentifierToken())).contains(name))) {
                    // a parameter of the function the code is in: boxed too when a lambda or an anonymous class captures it and something assigns it
                    for (HNDeclareIdentifier param : ((HNDeclareInvokable) a).getArguments()) {
                        if (java.util.Arrays.asList(HNodeUtils.flattenNames(param.getIdentifierToken())).contains(name) && !param.isVarArg()) {
                            uses.computeIfAbsent(param, k -> new ArrayList<>()).add(node);
                            if (crossed) {
                                captured.add(param);
                            }
                            if (isAssignmentTarget(ancestors.get(ancestors.size() - 1), node)) {
                                assigned.add(param);
                            }
                        }
                    }
                    break;
                } else if (a instanceof HNFor && ((HNFor) a).getInitExprs().stream().anyMatch(x -> x instanceof HNDeclareIdentifier
                        && java.util.Arrays.asList(HNodeUtils.flattenNames(((HNDeclareIdentifier) x).getIdentifierToken())).contains(name))) {
                    break;// a loop variable: not boxed
                }
                child = a;
            }
        }
        ancestors.add(node);
        for (JNode c : node.getChildrenNodes()) {
            if (c instanceof HNode) {
                walkForBoxing((HNode) c, ancestors, captured, assigned, uses);
            }
        }
        if (node instanceof net.hl.compiler.ast.extra.HXInvokableCall && ((net.hl.compiler.ast.extra.HXInvokableCall) node).getBase() != null) {
            // the receiver of a call (`expr` of `expr.get()`) is not among the node's children
            walkForBoxing(((net.hl.compiler.ast.extra.HXInvokableCall) node).getBase(), ancestors, captured, assigned, uses);
        }
        ancestors.remove(ancestors.size() - 1);
    }

    private static boolean isAssignmentTarget(HNode parent, HNode node) {
        if (parent instanceof HNAssign) {
            return ((HNAssign) parent).getLeft() == node;
        }
        if (parent instanceof HNOpBinaryCall) {
            String op = ((HNOpBinaryCall) parent).getName();
            return ((HNOpBinaryCall) parent).getLeft() == node && op != null && op.endsWith("=") && !op.equals("==") && !op.equals("!=")
                    && !op.equals("<=") && !op.equals(">=") && !op.equals("===") && !op.equals("!==");
        }
        if (parent instanceof HNOpUnaryCall) {
            String op = ((HNOpUnaryCall) parent).getName();
            return "++".equals(op) || "--".equals(op);
        }
        return false;
    }

    private boolean isBoxed(HNode declaration) {
        return boxedLocals.contains(declaration);
    }


    private StringPrec JNodeHIdentifier_ToString(HNIdentifier node, HGenCompilationUnitContext cuctx, JNodePath path) {
        InlineContext ctx = inlineStack.peek();
        if (ctx != null && ctx.values.containsKey(node.getName())) {
            return new StringPrec(ctx.values.get(node.getName()));
        }
        return new StringPrec(inlName(node.getName()) + (boxedUses.contains(node) ? ".value" : ""));
    }

    private StringPrec onReturn(HNReturn node, HGenCompilationUnitContext cuctx, JNodePath path) {
        InlineContext ctx = inlineStack.peek();
        if (ctx != null && ctx.resultVar != null) {
            // value form: the definition's return hands the result over and leaves the expansion
            return new StringPrec(node.getExpr() == null ? "break " + ctx.label + ";"
                    : "{ " + ctx.resultVar + " = " + nodeToString(node.getExpr(), cuctx, path) + "; break " + ctx.label + "; }");
        }
        if (ctx != null) {
            // the definition's own return leaves its expansion (the construct has no value in statement form)
            return new StringPrec(node.getExpr() == null ? "break " + ctx.label + ";"
                    : "{ Object $unused = " + nodeToString(node.getExpr(), cuctx, path) + "; break " + ctx.label + "; }");
        }
        HNode rv = node.getExpr();
        if (rv != null && (rv instanceof HNFor || rv instanceof HNTryCatch || rv instanceof HNSwitch && ((HNSwitch) rv).isExpressionMode()) && rv.getElement() != null
                && rv.getElement().getType() != null && !JTypeUtils.isVoid(rv.getElement().getType())) {
            // `return for(…) -> e` / `return try e catch x`: expanded before the return, like a declaration's value
            // the method's declared type is the target (`Set<St>`), not what the branches agree on (`Set<Object>`: an empty `Set.of()` has no element type)
            JType target = rv.getElement().getType();
            JNode owner = node.getParentNode();
            while (owner != null && !(owner instanceof HNDeclareInvokable) && !(owner instanceof HNLambdaExpression)) {
                owner = owner.getParentNode();
            }
            if (owner instanceof HNDeclareInvokable && ((HNDeclareInvokable) owner).getReturnType() != null
                    && !JTypeUtils.isVoid(((HNDeclareInvokable) owner).getReturnType())) {
                target = ((HNDeclareInvokable) owner).getReturnType();
            }
            String[] expansion = valueExpansion(rv, cuctx.nameWithImports(target), cuctx, path.append(node));
            if (expansion != null) {
                return new StringPrec(expansion[0] + "\nreturn " + expansion[1] + ";");
            }
        }
        return new StringPrec(
                "return "
                + (node.getExpr() == null ? "" : nodeToString(node.getExpr(), cuctx, path))
                + ";"
        );
    }

    private StringPrec onSwitch(HNSwitch node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.isExpressionMode() && node.getCaseHooks() == null && node.getElement() != null
                && node.getElement().getType() != null && !JTypeUtils.isVoid(node.getElement().getType())) {
            String declType = cuctx.nameWithImports(node.getElement().getType().boxed());
            String[] expansion = switchValue(node, declType, cuctx, path);
            return new StringPrec("((java.util.function.Supplier<" + declType + ">)(() -> {\n"
                    + expansion[0] + "return " + expansion[1] + ";\n})).get()");
        }
        if (node.getCaseHooks() != null) {
            // a user switch: the subject is evaluated once, then `if (caseOf(s, v1) || caseOf(s, v2)) {…} else if … else {default}`
            String subject = "$s" + (++inlineCounter);
            StringBuilder sb = new StringBuilder("{\n");
            sb.append(cuctx.nameWithImports(node.getExpr().getElement().getType())).append(" ").append(subject).append(" = ")
                    .append(nodeToString(node.getExpr(), cuctx, path)).append(";\n");
            boolean first = true;
            for (int i = 0; i < node.getCases().size(); i++) {
                HNSwitch.SwitchCase c = (HNSwitch.SwitchCase) node.getCases().get(i);
                StringBuilder cond = new StringBuilder();
                for (int k = 0; k < c.getWhenNodes().size(); k++) {
                    net.thevpc.jeep.JMethod hook = node.getCaseHooks().get(i).get(k);
                    cond.append(k > 0 ? " || " : "").append(cuctx.nameWithImports(hook.getDeclaringType())).append(".")
                            .append(hook.getName()).append("(").append(subject).append(", ")
                            .append(nodeToString(c.getWhenNodes().get(k), cuctx, path)).append(")");
                }
                sb.append(first ? "if(" : " else if(").append(cond).append(")")
                        .append(asBlock(nodeToStatementString(c.getDoNode(), cuctx, path).toString()));
                first = false;
            }
            if (node.getElseNode() != null) {
                String d = asBlock(nodeToStatementString(node.getElseNode(), cuctx, path).toString());
                sb.append(first ? "" : " else ").append(d);
            }
            return new StringPrec(sb.append("\n}").toString());
        }
        boolean needsChain = false;
        if (node.getSwitchType() == HNSwitch.SwitchType.CASE) {
            for (HNSwitch.SwitchBranch br : node.getCases()) {
                if (br instanceof HNSwitch.SwitchCase) {
                    for (HNode w : ((HNSwitch.SwitchCase) br).getWhenNodes()) {
                        JType wt = w.getElement() == null ? null : w.getElement().getType();
                        String wn = wt == null ? "" : (wt.getRawType() == null ? wt.getName() : wt.getRawType().getName());
                        needsChain |= wn.equals("net.hl.lang.IntRange") || wn.equals("java.util.regex.Pattern")
                                || wt != null && !"null".equals(wt.getName()) && cuctx.types().forName("net.hl.lang.IntRange").isAssignableFrom(wt);
                    }
                }
            }
        }
        if (needsChain && node.getCaseHooks() == null && !node.getCases().isEmpty()) {
            // ranges and regexes are not Java constants: the first clause that matches runs (arrow semantics)
            String subject = "$s" + (++inlineCounter);
            String matched = "$m" + inlineCounter;
            JType st = node.getExpr().getElement().getType();
            StringBuilder sb = new StringBuilder("{\n");
            sb.append(cuctx.nameWithImports(st.isPrimitive() ? st : st)).append(" ").append(subject).append(" = ")
                    .append(nodeToString(node.getExpr(), cuctx, path)).append(";\nboolean ").append(matched).append(" = false;\n");
            for (HNSwitch.SwitchBranch br : node.getCases()) {
                HNSwitch.SwitchCase c = (HNSwitch.SwitchCase) br;
                StringBuilder cond = new StringBuilder();
                for (int k = 0; k < c.getWhenNodes().size(); k++) {
                    cond.append(k > 0 ? " || " : "").append(caseMatches(subject, st, c.getWhenNodes().get(k), cuctx, path));
                }
                sb.append("if(!").append(matched).append(" && (").append(cond).append(")){ ").append(matched).append(" = true;\n")
                        .append(nodeToStatementString(c.getDoNode(), cuctx, path)).append("\n}\n");
            }
            if (node.getElseNode() != null) {
                sb.append("if(!").append(matched).append(")").append(asBlock(nodeToStatementString(node.getElseNode(), cuctx, path).toString()));
            }
            return new StringPrec(sb.append("\n}").toString());
        }
        if (node.getSwitchType() != HNSwitch.SwitchType.CASE && !node.getCases().isEmpty()) {
            // `is T v` / `if cond` clauses: the subject once, the first branch that matches runs
            String subject = "$s" + (++inlineCounter);
            String matched = "$m" + inlineCounter;
            StringBuilder sb = new StringBuilder("{\n");
            if (node.getExpr() != null) {
                sb.append(cuctx.nameWithImports(node.getExpr().getElement().getType().boxed())).append(" ").append(subject).append(" = ")
                        .append(nodeToString(node.getExpr(), cuctx, path)).append(";\n");
            }
            sb.append("boolean ").append(matched).append(" = false;\n");
            for (HNSwitch.SwitchBranch branch : node.getCases()) {
                sb.append(patternBranch(branch, subject, matched, nodeToStatementString(branch.getDoNode(), cuctx, path).toString(), cuctx, path));
            }
            if (node.getElseNode() != null) {
                sb.append("if(!").append(matched).append(")").append(asBlock(nodeToStatementString(node.getElseNode(), cuctx, path).toString()));
            }
            return new StringPrec(sb.append("\n}").toString());
        }
        HNode ee = node.getExpr();
        StringBuilder sb = new StringBuilder();
        sb.append("\nswitch(").append(nodeToString(ee, cuctx, path)).append("){");
        for (HNSwitch.SwitchBranch aCase : node.getCases()) {
            StringBuilder sb2 = new StringBuilder();
            if (aCase instanceof HNSwitch.SwitchCase) {
                for (HNode whenNode : ((HNSwitch.SwitchCase) aCase).getWhenNodes()) {
                    sb2.append("\ncase ").append(nodeToString(whenNode, cuctx, path)).append(": ");
                }
                sb2.append(nodeToStatementString(aCase.getDoNode(), cuctx, path));
                HNSwitch.SwitchCase cc = (HNSwitch.SwitchCase) aCase;
                HNode doNode = cc.getDoNode();
                boolean colonForm = cc.getOp() != null && ":".equals(cc.getOp().image);
                if (colonForm && net.hl.compiler.parser.HDialectV1.currentProjectIsV1() && doNode instanceof HNBlock
                        && ((HNBlock) doNode).getStatements().isEmpty()) {
                    // v1 clauses never fall through: several values sharing a block are written `case A, B:`
                    throw new IllegalStateException("HL-E-FALLTHROUGH: a `case x:` clause with no statements does not fall through into the next one; "
                            + "write the values together, `case a, b:`");
                }
                if (HNodeUtils.requireExplicitBreak(doNode)) {
                    sb2.append("\nbreak;");// no clause falls through into the next one
                }
            } else {
                throw new JShouldNeverHappenException();
            }
            sb.append(indent(sb2.toString()));
        }
        if (node.getElseNode() != null) {
            sb.append("\n").append(indent(
                    "default: " + nodeToStatementString(node.getElseNode(), cuctx, path)
            ));
        }
        sb.append("\n}");
        if (ee instanceof HNDeclareIdentifier) {
            return new StringPrec("{\n"
                    + indent(sb.toString())
                    + "\n}"
            );
        }
        return new StringPrec(sb.toString());
    }

    private StringPrec JNodeHOpClass_ToString(HNDotClass node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(node.getTypeRefName().getTypenameOrVar().name() + ".class");
    }

    private StringPrec onDotThis(HNDotThis node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(node.getTypeRefName().getTypenameOrVar().name() + (node.isSuperRef() ? ".super" : ".this"));
    }

    private final java.util.Map<HNode, String> leapLabels = new java.util.IdentityHashMap<>();

    /** `break 1` leaves two loops: the target is the loop (leaps + 1) levels up, which gets a Java label (the body is printed before the loop) */
    private String leapTarget(HNBreakOrContinue node, JNodePath path) {
        int leaps = node.leapVal();
        if (leaps <= 0) {
            return null;
        }
        int seen = 0;
        for (int i = 0; i < path.size(); i++) {
            JNode p = path.parent(i);
            if (p instanceof HNFor || p instanceof HNWhile) {
                if (++seen == leaps + 1) {
                    return leapLabels.computeIfAbsent((HNode) p, k -> "$loop" + leapLabels.size());
                }
            }
        }
        throw new IllegalStateException("HL-E-LEAP: `" + (node instanceof HNBreak ? "break " : "continue ") + leaps + "` leaves more loops than enclose it");
    }

    /** the Java label a `break N` / `continue N` inside the loop asked for */
    private StringPrec withLeapLabel(HNode loop, StringPrec printed) {
        String label = leapLabels.get(loop);
        return label == null ? printed : new StringPrec(label + ": " + printed);
    }

    private StringPrec onBreak(HNBreak node, HGenCompilationUnitContext cuctx, JNodePath path) {
        String target = leapTarget(node, path);
        if (target != null) {
            return new StringPrec("break " + target);
        }
        if (node.getLabel() == null) {
            return new StringPrec("break");
        }
        return new StringPrec("break " + node.getLabel());
    }

    private StringPrec onContinue(HNContinue node, HGenCompilationUnitContext cuctx, JNodePath path) {
        // (this used to emit `break`: every `continue` ended its loop)
        String target = leapTarget(node, path);
        if (target != null) {
            return new StringPrec("continue " + target);
        }
        if (node.getLabel() == null) {
            return new StringPrec("continue");
        }
        return new StringPrec("continue " + node.getLabel());
    }

    private StringPrec onFor(HNFor node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.isExpressionMode() && node.getHook() == null && node.isIteratorType()
                && node.getElement() != null && node.getElement().getType() != null
                && !JTypeUtils.isVoid(node.getElement().getType())) {
            // a value `for` nested inside a larger expression: wrap the statement expansion in an immediately invoked supplier
            String declType = cuctx.nameWithImports(node.getElement().getType());
            String[] expansion = forExpansion(node, declType, cuctx, path);
            if (expansion != null) {
                return new StringPrec("((java.util.function.Supplier<" + declType + ">)(() -> {\n"
                        + expansion[0] + "return " + expansion[1] + ";\n})).get()");
            }
        }
        if (node.getHook() != null && node.getInitExprs().size() == 1
                && node.getInitExprs().get(0) instanceof HNDeclareIdentifier) {
            HNDeclareIdentifier init = (HNDeclareIdentifier) node.getInitExprs().get(0);
            String var = ((HNDeclareTokenIdentifier) init.getIdentifierToken()).getName();
            String type = cuctx.nameWithImports(init.getIdentifierType());
            String domain = nodeToString((HNode) init.getInitValue(), cuctx, path.append(node)).toString();
            String body = node.getBody() == null ? "{}" : asBlock(nodeToString(node.getBody(), cuctx, path.append(node)).toString());
            if (node.getFilter() != null) {
                body = "{ if(" + nodeToString(node.getFilter(), cuctx, path.append(node)) + ")" + body + " }";
            }
            net.thevpc.jeep.JMethod hook = node.getHook();
            HNDeclareInvokable decl = inlineDeclarations.get(hook);
            if (decl != null && decl.getArguments().size() == 2) {
                pendingConsumers = new HashMap<>();
                pendingConsumers.put(nameOf(decl.getArguments().get(1)), new String[]{type, var});
                String expanded = expandInline(decl, new String[]{domain, null}, new String[]{null, body}, cuctx, path);
                pendingConsumers = null;
                if (expanded != null) {
                    return new StringPrec(expanded);
                }
            }
            return new StringPrec(cuctx.nameWithImports(hook.getDeclaringType()) + "." + hook.getName()
                    + "(" + domain + ", (" + var + ") -> " + body + ");");
        }
        boolean iter = node.isIteratorType();
        if (iter && node.getInitExprs().size() == 1 && node.getInitExprs().get(0) instanceof HNDeclareIdentifier) {
            HNDeclareIdentifier t = (HNDeclareIdentifier) node.getInitExprs().get(0);
            if (t.getIdentifierToken() instanceof HNDeclareTokenTuple && t.getInitValue() != null) {
                JType initType = t.getInitValue().getElement() == null ? null : t.getInitValue().getElement().getType();
                if (initType != null && !HTypeUtils.isTupleType(initType)) {
                    ElementTypeAndConstraint cc = HTypeUtils.resolveIterableComponentType(initType, cuctx.types());
                    if (cc != null && cc.valType != null && HTypeUtils.isTupleType(cc.valType)) {
                        HNDeclareTokenTuple tupleToken = (HNDeclareTokenTuple) t.getIdentifierToken();
                        String v = nextVar();
                        StringBuilder sb = new StringBuilder();
                        sb.append("for(").append(cuctx.nameWithImports(cc.valType)).append(" ").append(v).append(" : ")
                                .append(nodeToString(t.getInitValue(), cuctx, path.append(node))).append(") {\n");
                        HNDeclareTokenTupleItem[] identifiers = tupleToken.getItems();
                        for (int i = 0; i < identifiers.length; i++) {
                            HNDeclareTokenIdentifier identifier = (HNDeclareTokenIdentifier) identifiers[i];
                            String identifierName = inlName(identifier.getName());
                            JType elementType = identifier.getIdentifierType();
                            sb.append(indent(cuctx.nameWithImports(elementType) + " " + identifierName + " = (("
                                    + cuctx.nameWithImports(elementType) + ")" + v + ".valueAt(" + i + "));")).append("\n");
                        }
                        HNode body = node.getBody();
                        if (node.getFilter() != null) {
                            sb.append(indent("if(" + nodeToString(node.getFilter(), cuctx, path.append(node)) + ")"));
                            sb.append(asBlock(nodeToStatementString(body, cuctx, path.append(node)).toString())).append("\n");
                        } else {
                            sb.append(indent(nodeToStatementString(body, cuctx, path.append(node)).toString())).append("\n");
                        }
                        sb.append("}");
                        return new StringPrec(sb.toString());
                    }
                }
            }
        }
        boolean tuple = false;
        for (HNode initExpr : node.getInitExprs()) {
            if (initExpr instanceof HNDeclareIdentifier) {
                tuple = ((HNDeclareIdentifier) initExpr).getIdentifierToken() instanceof HNDeclareTokenTuple;
                break;
            }
        }
        if ((node.getInitExprs().size() == 1 || !node.isIteratorType()) && !tuple) {
            StringBuilder sb = new StringBuilder();
            if (node.getLabel() != null) {
                sb.append(node.getLabel() + ": ");
            }
            sb.append("for(");
            List<HNode> initExprs = node.getInitExprs();
            for (int i = 0; i < initExprs.size(); i++) {
                if (i > 0) {
                    sb.append(",");
                }
                HNDeclareIdentifier initExpr = (HNDeclareIdentifier) initExprs.get(i);
                sb.append(cuctx.nameWithImports(initExpr.getIdentifierType()));
                sb.append(" ");
                String identifierName = inlName(((HNDeclareTokenIdentifier) initExpr.getIdentifierToken()).getName());
                sb.append(identifierName);
                sb.append(iter ? ":" : "=");//initExpr.getAssignOperator().image
                HNode initValue = (HNode) initExpr.getInitValue();
                StringPrec obj = nodeToString(initValue, cuctx, path.append(node));
                sb.append(obj);
                if (initValue.getElement() != null && cuctx.types().forName(IntRange.class.getName()).isAssignableFrom(initValue.getElement().getType())) {
                    //i can do better here to transform the foreach to a simple for
                    //OPTIMIZE ME LATER
                    sb.append(".toIntArray()");
                }
            }
            if (!iter) {
                sb.append(";");
                if (node.getFilter() != null) {
                    sb.append(nodeToString(node.getFilter(), cuctx, path.append(node)));
                }
                sb.append(";");
                List<HNode> incs = node.getIncs();
                for (int i = 0; i < incs.size(); i++) {
                    if (i > 0) {
                        sb.append(",");
                    }
                    HNode inc = incs.get(i);
                    sb.append(nodeToString(inc, cuctx, path.append(node)));
                }
            }
            sb.append(")");
            if (iter && (node.getFilter() != null || node.getIncs().size() > 0)) {
                sb.append("{");
                if (node.getFilter() != null) {
                    sb.append("\n").append(indent("if(" + nodeToString(node.getFilter(), cuctx, path.append(node)).toString() + "){\n"));
                    sb.append("\n").append(indent(indent(nodeToStatementString(node.getBody(), cuctx, path.append(node)).toString())));
                    sb.append("\n").append(indent("}"));
                } else {
                    sb.append("\n").append(indent(nodeToStatementString(node.getBody(), cuctx, path.append(node)).toString()));
                }
                for (HNode inc : node.getIncs()) {
                    sb.append("\n").append(indent(nodeToString(inc, cuctx, path.append(node)).toString()));
                }
                sb.append("\n}");
            } else {
                HNode b = node.getBody();
                if (b == null) {
                    sb.append("{}");
                } else if (b instanceof HNBlock) {
                    sb.append(nodeToString(b, cuctx, path.append(node)));
                } else {
                    sb.append("{\n");
                    sb.append(indent(nodeToStatementString(b, cuctx, path.append(node)).toString()));
                    sb.append("\n}");
                }
            }
            return new StringPrec(sb.toString());
        }
        if (iter) {
            //
            //  for((i,j):fct(),h:1..6,i%2==0){
            //      println(i,j);
            //  }
            //  ==>
            //  Tuple<int[],int[]> r=fct();
            //  int[] ha=[1..6];
            //  for(i:r._1){
            //      println(i,j);
            //  }
            //
            //

            StringBuilder sb = new StringBuilder();
            sb.append("//complex form of for statement\n");
            List<ForEachDec> list = new ArrayList<>();
            for (HNode initExpr : node.getInitExprs()) {
                HNDeclareIdentifier t = (HNDeclareIdentifier) initExpr;
                HNDeclareToken identifierToken = t.getIdentifierToken();
                HNode initValue = (HNode) t.getInitValue();
                if (identifierToken instanceof HNDeclareTokenTuple) {
                    HNDeclareTokenTuple tupleToken = (HNDeclareTokenTuple) identifierToken;
                    String v = nextVar();
                    JType tupleType = initValue.getElement().getType();
                    sb.append("\n").append(cuctx.nameWithImports(tupleType))
                            .append(" ").append(v)
                            .append("=")
                            .append(nodeToString(initValue, cuctx, path)).append(";");
                    HNDeclareTokenTupleItem[] identifiers = tupleToken.getItems();
                    for (int i = 0; i < identifiers.length; i++) {
                        HNDeclareTokenIdentifier identifier = (HNDeclareTokenIdentifier) identifiers[i];
                        String identifierName = inlName(identifier.getName());

                        JType iterableType = tupleType.getActualTypeArguments()[i];
                        JType elementType = identifier.getIdentifierType();
                        list.add(new ForEachDec(
                                identifierName,
                                cuctx.nameWithImports(elementType),
                                "((" + cuctx.nameWithImports(iterableType) + ")" + v + ".valueAt(" + i + "))"
                        ));
                    }
                } else if (identifierToken instanceof HNDeclareTokenIdentifier) {
                    String identifierName = inlName(((HNDeclareTokenIdentifier) identifierToken).getName());
                    list.add(new ForEachDec(
                            identifierName,
                            cuctx.nameWithImports(t.getIdentifierType()),
                            nodeToString(initValue, cuctx, path.append(node)).toString()
                    ));
                } else {
                    throw new JShouldNeverHappenException();
                }
            }
            String s = "";
            for (int i = list.size() - 1; i >= 0; i--) {
                ForEachDec forEachDec = list.get(i);
                if (i == list.size() - 1) {
                    StringBuilder sb2 = new StringBuilder();
                    sb2.append("for(" + forEachDec.type + " " + forEachDec.name + ":" + forEachDec.value + ")");
                    if (node.getFilter() != null || node.getIncs().size() > 0) {
                        sb2.append("{");
                        if (node.getFilter() != null) {
                            sb2.append("\n").append(indent("if(" + nodeToString(node.getFilter(), cuctx, path.append(node)).toString() + "){\n"));
                            sb2.append("\n").append(indent(indent(nodeToStatementString(node.getBody(), cuctx, path.append(node)).toString())));
                            sb2.append("\n").append(indent("}"));
                        } else {
                            sb2.append("\n").append(indent(nodeToStatementString(node.getBody(), cuctx, path.append(node)).toString()));
                        }
                        for (HNode inc : node.getIncs()) {
                            sb2.append("\n").append(indent(nodeToString(inc, cuctx, path.append(node)).toString()));
                        }
                        sb2.append("\n}");
                    } else {
                        sb2.append(nodeToString(node.getBody(), cuctx, path.append(node)).toString());
                    }
                    s = sb2.toString();
                } else {
                    StringBuilder sb2 = new StringBuilder();
                    sb2.append("for(" + forEachDec.type + " " + forEachDec.name + ":" + forEachDec.value + ")");
                    sb2.append("{\n");
                    sb2.append(indent(s));
                    sb2.append("\n}");
                    s = sb2.toString();
                }
            }
            sb.append(s);
            return new StringPrec(sb.toString());
        } else {
            //
            //  for((i,j)=fct(),h=1;i%2==0;i++){
            //      println(i,j);
            //  }
            //  ==>
            //  Tuple<int[],int[]> r=fct();
            //  int[] ha=[1..6];
            //  for(i:r._1){
            //      println(i,j);
            //  }
            //
            //

            StringBuilder sb = new StringBuilder();
            sb.append("//complex form of for statement\n");
            List<ForEachDec> list = new ArrayList<>();
            for (HNode initExpr : node.getInitExprs()) {
                HNDeclareIdentifier t = (HNDeclareIdentifier) initExpr;
                HNode initValue = (HNode) t.getInitValue();
                if (t.getIdentifierToken() instanceof HNDeclareTokenTuple) {
                    HNDeclareTokenTuple tuToken = (HNDeclareTokenTuple) t.getIdentifierToken();
                    String v = nextVar();
                    JType tupleType = initValue.getElement().getType();
                    sb.append("\n").append(cuctx.nameWithImports(tupleType))
                            .append(" ").append(v)
                            .append("=")
                            .append(nodeToString(initValue, cuctx, path));
                    HNDeclareTokenIdentifier[] identifiers = HNodeUtils.flatten(tuToken);
                    for (int i = 0; i < identifiers.length; i++) {
                        HNDeclareTokenIdentifier identifier = identifiers[i];
                        JType elementType = identifier.getIdentifierType();
                        String identifierName = inlName(identifier.getName());
                        list.add(new ForEachDec(
                                identifierName,
                                cuctx.nameWithImports(elementType),
                                v + ".valueAt(" + i + ")"
                        ));
                    }
                } else {
                    HNDeclareTokenIdentifier tuToken = (HNDeclareTokenIdentifier) t.getIdentifierToken();
                    String identifierName = inlName(tuToken.getName());
                    list.add(new ForEachDec(
                            identifierName,
                            cuctx.nameWithImports(t.getIdentifierType()),
                            nodeToString(initValue, cuctx, path.append(node)).toString()
                    ));
                }
            }
            sb.append("for(");
            for (int i = 0; i < list.size(); i++) {
                ForEachDec forEachDec = list.get(i);
                if (i > 0) {
                    sb.append(",");
                }
                sb.append(forEachDec.type + " " + forEachDec.name + "=" + forEachDec.value);
            }
            sb.append(";");
            if (node.getFilter() != null) {
                sb.append(nodeToString(node.getFilter(), cuctx, path.append(node)));
            }
            sb.append(";");
            List<HNode> incs = node.getIncs();
            for (int i = 0; i < incs.size(); i++) {
                HNode inc = incs.get(i);
                if (i > 0) {
                    sb.append(",");
                }
                sb.append(nodeToString(inc, cuctx, path.append(node)).toString());
            }
            sb.append(")");
            HNode b = node.getBody();
            if (b == null) {
                sb.append("{}");
            } else if (b instanceof HNBlock) {
                sb.append(nodeToString(b, cuctx, path.append(node)));
            } else {
                sb.append("{\n");
                sb.append(indent(nodeToStatementString(b, cuctx, path.append(node)).toString()));
                sb.append("\n}");
            }
            return new StringPrec(sb.toString());
        }
    }

    private StringPrec onWhile(HNWhile node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.getHook() != null) {
            net.thevpc.jeep.JMethod hook = node.getHook();
            String cond = nodeToString(node.getExpr(), cuctx, path.append(node)).toString();
            String body = asBlock(nodeToString(node.getBlock(), cuctx, path.append(node)).toString());
            HNDeclareInvokable decl = inlineDeclarations.get(hook);
            if (decl != null && decl.getArguments().size() == 2) {
                String expanded = expandInline(decl, new String[]{null, null}, new String[]{cond, body}, cuctx, path);
                if (expanded != null) {
                    return new StringPrec(expanded);
                }
            }
            return new StringPrec(cuctx.nameWithImports(hook.getDeclaringType()) + "." + hook.getName()
                    + "(() -> " + cond + ", () -> " + body + ");");
        }
        StringBuilder sb = new StringBuilder();
        if (node.getLabel() != null) {
            sb.append(node.getLabel() + ": ");
        }
        sb.append("while");
        sb.append("(");
        sb.append(nodeToString(node.getExpr(), cuctx, path.append(node)));
        sb.append(")");
        sb.append(nodeToString(node.getBlock(), cuctx, path));
        return new StringPrec(sb.toString());
    }

    /** `if` used as a value (return, assignment, argument, operand): a Java conditional expression */
    private StringPrec ifAsExpression(HNIf node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder("(");
        int n = node.getBranches().size();
        for (int i = 0; i < n; i++) {
            sb.append(nodeToString(node.getBranches().get(i).getWhenNode(), cuctx, path.append(node)));
            sb.append(" ? ");
            sb.append(nodeToString(node.getBranches().get(i).getDoNode(), cuctx, path.append(node)));
            sb.append(" : ");
        }
        sb.append(nodeToString(node.getElseNode(), cuctx, path.append(node)));
        return new StringPrec(sb.append(")").toString());
    }

    private static boolean isValueIf(HNIf node) {
        if (node.getElseNode() == null || node.getElseNode() instanceof HNBlock) {
            return false;
        }
        for (HNIf.WhenDoBranchNode b : node.getBranches()) {
            if (b.getDoNode() instanceof HNBlock) {
                return false;
            }
        }
        JNode parent = node.getParentNode();
        // a statement sits directly in a block; an `else if` chain is part of the same if
        return parent != null && !(parent instanceof HNBlock) && !(parent instanceof HNIf) && !(parent instanceof HNIf.WhenDoBranchNode);
    }

    /**
     * `if` whose conditions are not all booleans: each non-boolean condition calls the user's `ifElse` for its type, with the
     * branches as lazy lambdas; the next branches of an `else if` chain go inside the else lambda, so later conditions are only
     * evaluated when reached. Boolean conditions in the chain stay native (a conditional expression, or an `if` statement).
     */
    private StringPrec ifWithHooks(HNIf node, int i, HGenCompilationUnitContext cuctx, JNodePath path) {
        boolean value = node.isValueForm();
        int n = node.getBranches().size();
        if (i >= n) {
            if (node.getElseNode() == null) {
                return new StringPrec(value ? "null" : "{}");
            }
            return nodeToString(node.getElseNode(), cuctx, path.append(node));
        }
        HNIf.WhenDoBranchNode branch = node.getBranches().get(i);
        String cond = nodeToString(branch.getWhenNode(), cuctx, path.append(node)).toString();
        String then = nodeToString(branch.getDoNode(), cuctx, path.append(node)).toString();
        String rest = ifWithHooks(node, i + 1, cuctx, path).toString();
        net.thevpc.jeep.JMethod hook = node.getHooks().get(i);
        if (hook == null) {
            if (value) {
                return new StringPrec("(" + cond + " ? " + then + " : " + rest + ")");
            }
            return new StringPrec("if(" + cond + ")" + asBlock(then) + " else " + asBlock(rest));
        }
        if (!value) {
            String expanded = inlineStatementHook(hook, cond, asBlock(then), asBlock(rest), cuctx, path);
            if (expanded != null) {
                return new StringPrec(expanded);
            }
        }
        String target = cuctx.nameWithImports(hook.getDeclaringType()) + "." + hook.getName();
        if (value) {
            return new StringPrec(target + "(" + cond + ", () -> " + then + ", () -> " + rest + ")");
        }
        return new StringPrec(target + "(" + cond + ", () -> " + asBlock(then) + ", () -> " + asBlock(rest) + ")");
    }

    /** `if (c) x()` followed by `else`: the statement needs its own `;` (a block does not) */
    private static String statementBody(String body, boolean followedByElse) {
        String t = body.trim();
        if (!followedByElse || t.endsWith(";") || t.endsWith("}")) {
            return body;
        }
        return body + ";";
    }

    private static String asBlock(String statement) {
        String t = statement.trim();
        if (t.startsWith("{") && t.endsWith("}")) {
            return t;
        }
        return "{ " + (t.endsWith(";") || t.endsWith("}") ? t : t + ";") + " }";
    }

    private StringPrec JNodeHIf_ToString(HNIf node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.hasHooks()) {
            return ifWithHooks(node, 0, cuctx, path);
        }
        if (isValueIf(node)) {
            return ifAsExpression(node, cuctx, path);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < node.getBranches().size(); i++) {
            if (i == 0) {
                sb.append("if");
            } else {
                sb.append(" else if");
            }
            sb.append("(");
            sb.append(nodeToString(node.getBranches().get(i).getWhenNode(), cuctx, path.append(node)));
            sb.append(")");
            sb.append(statementBody(nodeToString(node.getBranches().get(i).getDoNode(), cuctx, path.append(node)).toString(),
                    node.getElseNode() != null || i + 1 < node.getBranches().size()));
        }
        if (node.getElseNode() != null) {
            sb.append(" else ");
            sb.append(nodeToString(node.getElseNode(), cuctx, path.append(node)));
        }
        return new StringPrec(sb.toString());
    }

    private StringPrec JNodeHArrayGet_ToString(HNArrayCall node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append(nodeToString(node.getArrayInstanceNode(), cuctx, path.append(node)));
        for (HNode index : node.getIndexNodes()) {
            sb.append("[");
            sb.append(nodeToString(index, cuctx, path.append(node)));
            sb.append("]");
        }
        return new StringPrec(sb.toString());
    }

    private StringPrec JNodeRaw_ToString(JNodeRaw node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec(node.javaCode);
    }

    private StringPrec onTuple(HNTuple node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append("new " + cuctx.nameWithImports(node.getElement().getType()))
                /*.append("<>")*/.append("(");
        for (int i = 0; i < node.getItems().length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(nodeToString(node.getItems()[i], cuctx, path));
        }
        sb.append(")");
        return new StringPrec(sb.toString());
    }

    private StringPrec onLambdaExpression(HNLambdaExpression node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder("(");
        List<HNDeclareIdentifier> arguments = node.getArguments();
        for (int i = 0; i < arguments.size(); i++) {
            HNDeclareIdentifier a = arguments.get(i);
            if (i > 0) {
                sb.append(",");
            }
            sb.append(cuctx.nameWithImports(a.getIdentifierType()));
            sb.append(" ");
            String identifierName = HNodeUtils.flattenNames(a.getIdentifierToken())[0];
            sb.append(identifierName);
        }
        sb.append(")");
        sb.append("->");
        if (node.isImmediateBody()) {
            sb.append(nodeToString(node.getBody(), cuctx, path.append(node)));
        } else {
            if (node.getReturnTypeName() == null || node.getReturnTypeName().name().equals("void")) {
                // (no result type recorded: the block has its own `return`s)
                sb.append(nodeToString(node.getBody(), cuctx, path.append(node)));
            } else {
                HNBlock body = (HNBlock) node.getBody();
                sb.append(blockWithReturnString(
                        body.getStatements(), cuctx, path.append(node)
                ));
            }
        }
        return new StringPrec(sb.toString());
    }

    private StringPrec onArrayNew(HNArrayNew node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            return onElementInvokable(node, node.getInits(), cuctx, path);
//        }

        HNode setter = node.getConstructor();
        if (setter == null) {
            StringBuilder sb = new StringBuilder("new ");
            JType arrayType = (JType) node.getElement().getType();
            sb.append(cuctx.nameWithImports(arrayType.rootComponentType()));
            for (int i = 0; i < node.getInits().length; i++) {
                sb.append("[");
                sb.append(nodeToString(node.getInits()[i], cuctx, path));
                sb.append("]");
            }
            return new StringPrec(sb.toString());
        } else {
            if (setter instanceof HNDeclareInvokable) {
                String t = cuctx.nameWithImports(cuctx.types().forName(HHelpers.class.getName()));
                StringBuilder sb = new StringBuilder(t).append(".").append("newArray") //                        .append(node.getInits().length)
                        ;
                sb.append("(");
                for (int i = 0; i < node.getInits().length; i++) {
                    if (i > 0) {
                        sb.append(",");
                    }
                    sb.append(nodeToString(node.getInits()[i], cuctx, path));
                }
                sb.append(",");
                setter.setUserObject("lambdaExpression");
                sb.append(nodeToString(setter, cuctx, path));
                sb.append(")");
                return new StringPrec(sb.toString());
            } else {
                String t = cuctx.nameWithImports(cuctx.types().forName(HHelpers.class.getName()));
                StringBuilder sb = new StringBuilder(t).append(".").append("newArray") //                        .append(node.getInits().length)
                        ;
                sb.append("(");
                for (int i = 0; i < node.getInits().length; i++) {
                    if (i > 0) {
                        sb.append(",");
                    }
                    sb.append(nodeToString(node.getInits()[i], cuctx, path));
                }
                sb.append(",");
                sb.append(nodeToString(setter, cuctx, path));
                sb.append(")");
                return new StringPrec(sb.toString());
            }
        }
    }

    private StringPrec JNodeHApplyWhenExistsOperator_ToString(HNOpCoalesce node, HGenCompilationUnitContext cuctx, JNodePath path) {
        String t = cuctx.nameWithImports(cuctx.types().forName(HHelpers.class.getName()));
        return new StringPrec(t + ".nonNull("
                + nodeToString(node.getLeft(), cuctx, path.append(node)) + ","
                + "()->" + nodeToString(node.getRight(), cuctx, path) + ")");
    }

    private StringPrec onObjectNew(HNObjectNew node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            return onElementInvokable(node, node.getInits(), cuctx, path);
//        }
        throw new JFixMeLaterException();
//        return JInvokable_ToString(node, element, cuctx, path);
    }

    private StringPrec onElementInvokable(HNode node, HNode[] argNodes, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (isElementInvokable(node)) {
        return onElementInvokable(node, ((HNode) node).getElement(), cuctx, path);
//        }
//        throw new JFixMeLaterException();
    }

    private StringPrec onElementInvokable(HNode node, HNElement element, HGenCompilationUnitContext cuctx, JNodePath path) {
        switch (element.getKind()) {
            case CONSTRUCTOR: {
                HNElementConstructor c = (HNElementConstructor) element;
                return onInvokable(node, null, c.getInvokable(),
                        HSharedUtils.getEvaluables(c.getArgNodes()),
                        cuctx, path);
            }
            case METHOD: {
                HNElementMethod c = (HNElementMethod) element;
                if (c.getArg0Kind() == HNElementMethod.Arg0Kind.BASE) {
                    List<JNode> aa = new ArrayList<>();
//                    aa.add();
                    aa.addAll(Arrays.asList(c.getArgNodes()));
                    return onInvokable(node, null, c.getInvokable(),
                            HSharedUtils.getEvaluables(c.getArgNodes()),
                            cuctx, path);
                }
                return onInvokable(node, null, c.getInvokable(),
                        HSharedUtils.getEvaluables(c.getArgNodes()),
                        cuctx, path);
            }
        }
        throw new JFixMeLaterException();
//        return JInvokable_ToString(node, element, cuctx, path);
    }

    private StringPrec onOpUnaryCall(HNOpUnaryCall node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            return onElementInvokable(node, new HNode[]{node.getExpr()}, cuctx, path);
//        }
        StringBuilder sb = new StringBuilder();
        if (node.isPrefixOperator()) {
            sb.append(node.getName());
        }
        sb.append("(");
        sb.append(nodeToString(node.getExpr(), cuctx, path.append(node)));
        sb.append(")");
        if (!node.isPrefixOperator()) {
            sb.append(node.getName());
        }
        return new StringPrec(sb.toString());
    }

//    private StringPrec JInvokablePrefilled_ToString(HNode node, JInvokablePrefilled impl, HLGenCompilationUnitContext cuctx, JNodePath path) {
//        JInvokable ii = impl.getInvokable();
//        return onInvokable(node, ii, impl.getEvaluables(), cuctx, path.append(node));
//    }
    private StringPrec onLiteralDefault(HNLiteralDefault node, HGenCompilationUnitContext cuctx, JNodePath path) {
        JType t = node.getElement().getType();
        if (t.isPrimitive()) {
            if (t.getName().equals("boolean")) {
                return new StringPrec("false");
            }
            if (t.getName().equals("char")) {
                return new StringPrec("'\0'");
            }
            if (t.getName().equals("byte")) {
                return new StringPrec("(byte)0");
            }
            if (t.getName().equals("short")) {
                return new StringPrec("(short)0");
            }
            if (t.getName().equals("int")) {
                return new StringPrec("0");
            }
            if (t.getName().equals("long")) {
                return new StringPrec("0L");
            }
            if (t.getName().equals("float")) {
                return new StringPrec("0.0f");
            }
            if (t.getName().equals("double")) {
                return new StringPrec("0.0");
            }
            throw new JParseException("Unsupported type " + t);
        } else {
            return new StringPrec("null");
        }
    }

    //    private StringPrec JNodeHField_ToString(HNField node, HLGenCompilationUnitContext cuctx, JNodePath path) {
//        HNode i = node.getInstanceNode();
//        JField f = node.getField();
//        if (f.isStatic()) {
//            return new StringPrec(cuctx.nameWithImports(f.declaringType()) + "." + f.name());
//        }
//        if (node.isNullableInstance()) {
//            String t = cuctx.nameWithImports(cuctx.types().forName(HHelpers.class.getName()));
////            int ii = nextNumber();
////            return t+".applyOrDefault("
////                    +nodeToString(i,cuctx,path.append(node))+","
////                    +"("+
////                    cuctx.nameWithImports(i.getType())
////                    +" x"+ii+")->x"+ii+"."+f.name()+")";
//            String varName = "_$";
//
//            return new StringPrec(t + ".applyOrDefault("
//                    + nodeToString(i, cuctx, path.append(node)) + ","
//                    + "(" + varName + ")->" + varName + "." + f.name() + ")");
//
//        } else {
//            return new StringPrec((i == null ? "this" : nodeToString(i, cuctx, path.append(node))) + "." + f.name());
//        }
//    }
    /** a value for a variable of the given type: a range stands for its elements when the variable is an `int[]` (`int[] a=3..9;`) */
    private String valueFor(HNode value, JType target, HGenCompilationUnitContext cuctx, JNodePath path) {
        String v = nodeToString(value, cuctx, path).toString();
        if (target != null && target.isArray() && target.componentType() != null && "int".equals(target.componentType().getName())
                && value.getElement() != null && value.getElement().getType() != null
                && cuctx.types().forName("net.hl.lang.IntRange").isAssignableFrom(value.getElement().getType())) {
            return v + ".toIntArray()";
        }
        return v;
    }

    private StringPrec onAssign(HNAssign node, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNElementAssign e = (HNElementAssign) node.getElement();
        StringBuilder sb = new StringBuilder();
//        if (HNodeUtils.isElementInvokable(node.getLeft())) {
//            return nodeToString(node.getLeft(), cuctx, path.append(node));
//        }
        JType targetType = node.getLeft().getElement() != null && node.getLeft().getElement().getType() != null
                ? node.getLeft().getElement().getType()
                : (e != null ? e.getType() : null);
        if (isLocalStatement(node) && targetType != null) {
            String[] expansion = valueExpansion(node.getRight(), cuctx.nameWithImports(targetType), cuctx, path.append(node));
            if (expansion != null) {
                return new StringPrec(expansion[0] + "\n" + nodeToString(node.getLeft(), cuctx, path.append(node)) + " = " + expansion[1]);
            }
        }
        return new StringPrec(nodeToString(node.getLeft(), cuctx, path.append(node)) + " = " + valueFor(node.getRight(), targetType, cuctx, path.append(node)));
//        if (node.getLeft() instanceof HNIdentifier) {
//            HNIdentifier vg = (HNIdentifier) node.getLeft();
//            return new StringPrec(vg.getName() + "=" + nodeToString(node.getRight(), cuctx, path.append(node)));
//        }else if (node.getLeft() instanceof HNBracketsPostfix) {
//        } else if (node.getLeft() instanceof HNTuple) {
//            StringBuilder sb = new StringBuilder();
//            int n = nextNumber();
//            sb.append(cuctx.nameWithImports(((HNTuple) node.getLeft()).getElement().getType()));
//            HNode[] items = ((HNTuple) node.getLeft()).getItems();
////            for (int i = 0; i < items.length; i++) {
////                if(i==0){
////                    sb.append("<");
////                }else{
////                    sb.append(",");
////                }
////                sb.append(cuctx.nameWithImports(items[i].getType().boxed()));
////                if(i==items.length-1){
////                    sb.append(">");
////                }
////            }
//            sb.append(" $" + n);
//            sb.append("=");
//            sb.append(nodeToString(node.getRight(), cuctx, path.append(node)));
//            sb.append(";");
//            HNode[] a = node.getTupleSubAssignments();
//            for (int i = 0; i < items.length; i++) {
//                sb.append("\n");
//                HNode item1 = (HNode) items[i];
//                HNode item = item1;
//                if (a == null || a[i] == null || a[i] instanceof HNAssign) {
//                    sb.append(Assign_ToString(
//                            new HNAssign(
//                                    item.copy(), JTokenUtils.createOpToken("="),
//                                    new JNodeRaw("(" + cuctx.nameWithImports(item1.getElement().getType()) + ")$" + n + ".valueAt(" + (i) + ")"),
//                                    item.startToken(),
//                                    item.endToken()
//                            ), cuctx, path
//                    ));
//                } else if (a[i] instanceof HXInvokableCall) {
//                    HXInvokableCall hc = (HXInvokableCall) a[i].copy();
//                    HNode[] args = hc.getArgs();
//                    args[args.length - 1] = new JNodeRaw("(" + cuctx.nameWithImports(item1.getElement().getType()) + ")$" + n + ".valueAt(" + (i) + ")");
//                    sb.append(nodeToString(
//                            hc, cuctx, path
//                    ));
//                } else {
//                    throw new JParseException("Unexpected");
//                }
//                sb.append(";");
//            }
//            return new StringPrec(sb.toString());
//        } else {
//            throw new JParseException("Unexpected");
//        }
    }

    private StringPrec JNodeHThis_ToString(HNThis node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec("this");
    }

    private StringPrec onSuper(HNSuper node, HGenCompilationUnitContext cuctx, JNodePath path) {
        return new StringPrec("super");
    }

    private static Object legacyField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    private StringPrec onLegacyConvertedCall(net.thevpc.jeep.impl.functions.ConvertedJMethod cm, HNode[] args,
                                             HGenCompilationUnitContext cuctx, JNodePath path) {
        Object otherObj = legacyField(cm, "other");
        Object convObj = legacyField(cm, "argConverters");
        Object resultObj = legacyField(cm, "resultConverter");
        if (!(otherObj instanceof JMethod)) {
            return new StringPrec(cm.getName() + "(" + joinNodes(args, cuctx, path) + ")");
        }
        JMethod other = (JMethod) otherObj;
        JConverter[] convs = convObj instanceof JConverter[] ? (JConverter[]) convObj : null;
        StringBuilder sb = new StringBuilder(other.getName()).append("(");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            StringPrec argText = nodeToString(args[i], cuctx, path);
            if (convs != null && i < convs.length && convs[i] != null) {
                argText = Convert_ToString(convs[i], argText, cuctx, path);
            }
            sb.append(argText);
        }
        sb.append(")");
        StringPrec out = new StringPrec(sb.toString());
        if (resultObj instanceof JConverter) {
            out = Convert_ToString((JConverter) resultObj, out, cuctx, path);
        }
        return out;
    }

    private String joinNodes(HNode[] args, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(nodeToString(args[i], cuctx, path));
        }
        return sb.toString();
    }

    private StringPrec onInvokableCall(HXInvokableCall node, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNode base = node.getBase();
        HNode[] args = node.getArgs();
        if (base == null && node.getInvokable() instanceof net.thevpc.jeep.impl.functions.ConvertedJMethod) {
            return onLegacyConvertedCall((net.thevpc.jeep.impl.functions.ConvertedJMethod) node.getInvokable(), args, cuctx, path);
        }
        if (base == null && node.getInvokable() != null) {
            String expanded = inlineCall(node.getInvokable(), args, cuctx, path);
            if (expanded != null) {
                return new StringPrec(expanded);
            }
        }
        InlineContext inl = inlineStack.peek();
        if (inl != null && base instanceof HNIdentifier && args.length == 1
                && inl.consumers.containsKey(((HNIdentifier) base).getName())) {
            // body.accept(e) of a Consumer parameter: the caller's loop body, with its variable bound to e
            String[] c = inl.consumers.get(((HNIdentifier) base).getName());
            return new StringPrec("{ " + c[0] + " " + c[1] + " = " + nodeToString(args[0], cuctx, path) + ";\n"
                    + inl.lazy.get(((HNIdentifier) base).getName()) + "\n}");
        }
        if (inl != null && base instanceof HNIdentifier && args.length == 0
                && inl.lazy.containsKey(((HNIdentifier) base).getName())) {
            // t.run() / t.get() of a lazy parameter: the caller's code, in place
            return new StringPrec(inl.lazy.get(((HNIdentifier) base).getName()));
        }
        StringBuilder sb = new StringBuilder();
        if (base != null) {
            sb.append(nodeToString(base, cuctx, path));
            sb.append(".");
        } else if (node.getInvokable() instanceof net.thevpc.jeep.JMethod) {
            // a top-level function is a static method of the module class: a class of the same file must name it
            // (an inherited instance method is also declared elsewhere, so only a type that is not an ancestor qualifies)
            net.thevpc.jeep.JMethod m = (net.thevpc.jeep.JMethod) node.getInvokable();
            JNode p = node.getParentNode();
            while (p != null && !(p instanceof HNDeclareType)) {
                p = p.getParentNode();
            }
            if (p != null && m.getDeclaringType() != null && !m.getDeclaringType().getName().equals(((HNDeclareType) p).getFullName())) {
                net.thevpc.jeep.JType enclosing = cuctx.types().forName(((HNDeclareType) p).getFullName());
                if (enclosing == null || !m.getDeclaringType().isAssignableFrom(enclosing)) {
                    sb.append(cuctx.nameWithImports(m.getDeclaringType())).append(".");
                }
            }
        }
        sb.append(node.getInvokable().getName());
        sb.append("(");
        for (int i = 0; i < args.length; i++) {
            HNode arg = args[i];
            if (i > 0) {
                sb.append(",");
            }
            if (args.length == 1 && node.getInvokable() instanceof net.thevpc.jeep.JMethod
                    && ((net.thevpc.jeep.JMethod) node.getInvokable()).getDeclaringType().getName().equals("net.hl.lang.HDefaults")
                    && (node.getInvokable().getName().equals("println") || node.getInvokable().getName().equals("print"))
                    && isObjectArray(arg)) {
                // println(String[]) would otherwise bind to the varargs overload and print the items one after the other
                sb.append("(Object) ");
            }
            sb.append(nodeToString(arg, cuctx, path));
        }
        sb.append(")");
        return new StringPrec(sb);
//        return onInvokable(node, base, node.getInvokable(), HSharedUtils.getEvaluables(node.getArgs()), cuctx, path.append(node));
    }

    private StringPrec Convert_ToString(JConverter converter, StringPrec anyResultString, HGenCompilationUnitContext cuctx, JNodePath path) {
        // a cast binds tighter than any binary operator: (Number)7/2 casts the 7 only
        // (the precedence carried by a string is not reliable for folded literals such as 7/2, so
        // anything that is not a plain name or number is parenthesised: extra parentheses are harmless)
        StringPrec operand = anyResultString.str.matches("[A-Za-z0-9_.$]+") ? anyResultString : new StringPrec("(" + anyResultString + ")");
        if (converter instanceof net.hl.compiler.core.invokables.HLJCompilerContext.StaticConstructorConverter) {
            JMethod m = ((net.hl.compiler.core.invokables.HLJCompilerContext.StaticConstructorConverter) converter).getMethod();
            return new StringPrec(cuctx.nameWithImports(m.getDeclaringType()) + "." + m.getName() + "(" + operand + ")");
        }
        if (converter instanceof CastJConverter) {
            CastJConverter c = (CastJConverter) converter;
            if (c.targetType().getType().equals(c.originalType().getType().boxed())) {
                return anyResultString;
            }
            return new StringPrec("((" + cuctx.nameWithImports(c.targetType().getType()) + ")" + operand + ")");
        }
        if (converter instanceof JTypeUtils.NumberToByteJConverter) {
            return new StringPrec("((Number)" + operand + ").byteValue()");
        }
        if (converter instanceof JTypeUtils.NumberToIntJConverter) {
            return new StringPrec("((Number)" + operand + ").intValue()");
        }
        if (converter instanceof JTypeUtils.NumberToShortJConverter) {
            return new StringPrec("((Number)" + operand + ").shortValue()");
        }
        if (converter instanceof JTypeUtils.NumberToLongJConverter) {
            return new StringPrec("((Number)" + operand + ").longValue()");
        }
        if (converter instanceof JTypeUtils.NumberToFloatJConverter) {
            return new StringPrec("((Number)" + operand + ").floatValue()");
        }
        if (converter instanceof JTypeUtils.NumberToDoubleJConverter) {
            return new StringPrec("((Number)" + operand + ").doubleValue()");
        }
        throw new IllegalArgumentException("Unsupported");
    }

    private StringPrec JLiteralValue_ToString(Object v, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (v == null) {
            return new StringPrec("null");
        }
        if (v instanceof String) {
            return new StringPrec("\"" + JToken.escapeString((String) v) + "\"");
        }
        if (v instanceof Character) {
            return new StringPrec("\'" + JToken.escapeString("" + (Character) v) + "\'");
        }
        if (v instanceof Long) {
            return new StringPrec(v + "L");// `1L << 40` is a long shift only if the literal stays a long
        }
        if (v instanceof Float && !((Float) v).isNaN() && !((Float) v).isInfinite()) {
            return new StringPrec(v + "f");
        }
        if (v instanceof Number) {
            return new StringPrec(String.valueOf(v));
        }
        if (v instanceof Boolean) {
            return new StringPrec(String.valueOf(v));
        }
        if (v instanceof Pattern) {

            return new StringPrec(
                    cuctx.nameWithImports(
                            cuctx.types().forName(java.util.regex.Pattern.class.getName()),
                            false)
                    + ".compile("
                    + JToken.quoteString(
                            v.toString()
                    )
                    + ")"
            );
        }
        throw new IllegalArgumentException("Unsupported Literal of type " + v.getClass().getName());
//        return String.valueOf(v);
    }

    private boolean isObjectArray(JEvaluable e) {
        return e instanceof JEvaluableNode && isObjectArray((HNode) ((JEvaluableNode) e).getNode());
    }

    /** an array of references: passed alone to a varargs `Object...` it would be spread */
    private boolean isObjectArray(HNode n) {
        JType t = n == null || n.getElement() == null ? null : n.getElement().getType();
        return t != null && t.isArray() && t.componentType() != null && !t.componentType().isPrimitive();
    }

    private boolean isArray(HNode n) {
        JType t = n == null || n.getElement() == null ? null : n.getElement().getType();
        return t != null && t.isArray();
    }

    private StringPrec concatOperand(HNode n, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringPrec s = nodeToString(n, cuctx, path);
        return isArray(n) ? new StringPrec("net.hl.lang.HDefaults.format(" + s + ")") : s;
    }

    private StringPrec JEvaluatable_ToString(JEvaluable e, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNode node = (HNode) path.parent(0);
        if (e instanceof JEvaluableNode) {
            return nodeToString((HNode) ((JEvaluableNode) e).getNode(), cuctx, path.append(node));
        }
        if (e instanceof JEvaluableConverter) {
            JEvaluableConverter c = (JEvaluableConverter) e;
            JConverter conv = c.getArgConverter();
            JEvaluable val = c.getValue();
            return Convert_ToString(conv, JEvaluatable_ToString(val, cuctx, path.append(node)), cuctx, path.append(node));
        }
        if (e instanceof JEvaluableValue) {
            JEvaluableValue c = (JEvaluableValue) e;
            Object o = ((JEvaluableValue) e).getObject();
            return JLiteralValue_ToString(o, cuctx, path.append(node));
        }
        throw new IllegalArgumentException("Unsupported");
    }

    private StringPrec binop(String op, StringPrec a, StringPrec b) {
        int prec = getJavaBinaryOperatorPrecedence(op);
        StringBuilder sb = new StringBuilder();
        if (prec < 0 || a.prec < prec) {
            sb.append("(");
            sb.append(a);
            sb.append(")");
        } else {
            sb.append(a);
        }
        if (op.length() > 1) {
            sb.append(" ");
        }
        sb.append(op);
        if (op.length() > 1) {
            sb.append(" ");
        }
        if (prec < 0 || b.prec < prec
                || b.str.startsWith("-")
                || b.str.startsWith("+")) {
            sb.append("(");
            sb.append(b);
            sb.append(")");
        } else {
            sb.append(b);
        }
        return new StringPrec(sb.toString(), prec);
    }

    private StringPrec unop(String op, int prec, StringPrec a) {
        StringBuilder sb = new StringBuilder();
        sb.append(op);
        if (a.prec < prec || a.str.startsWith("-")
                || a.str.startsWith("+")
                || a.str.startsWith("!")
                || a.str.startsWith("~")) {
            sb.append("(");
            sb.append(a);
            sb.append(")");
        } else {
            sb.append(a);
        }
        return new StringPrec(sb.toString(), prec);
    }

    private StringPrec onInvokable(HNode node, HNode base, JInvokable invokable, JEvaluable[] args, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (invokable instanceof ConvertedJMethod2) {
            ConvertedJMethod2 c = (ConvertedJMethod2) invokable;
            JArgumentConverter[] argConverters = c.getArgConverters();
            JInvokable other = c.getOther();
            int newArgCount = other.getSignature().argsCount();
            JEvaluable[] args2 = new JEvaluable[newArgCount];
            for (int i = 0; i < newArgCount; i++) {
                if (argConverters != null && argConverters[i] != null) {
                    if (argConverters[i] instanceof JArgumentConverterByIndex) {
                        int newIndex = ((JArgumentConverterByIndex) argConverters[i]).getNewIndex();
                        args2[i] = args[newIndex];
                    } else {
                        throw new JShouldNeverHappenException();
                    }
                } else {
                    args2[i] = args[i];
                }
            }
            JInstanceArgumentResolver ir = c.getInstanceArgumentResolver();
            if (ir == null) {
                throw new JShouldNeverHappenException();
            } else if (ir instanceof JInstanceArgumentResolverFromArgumentByIndex) {
                JInstanceArgumentResolverFromArgumentByIndex rr = (JInstanceArgumentResolverFromArgumentByIndex) ir;
                JEvaluableNode nn = (JEvaluableNode) args[rr.getInstanceArgumentIndex()];
                StringPrec s = onInvokable(node, (HNode) nn.getNode(), other, args2, cuctx, path/*.append(node)*/);
                if (c.getResultConverter() != null) {
                    s = Convert_ToString(c.getResultConverter(), s, cuctx, path/*.append(node)*/);
                }
                return s;
            } else {
                throw new JShouldNeverHappenException();
            }
        } else if (invokable instanceof JFunctionConverted) {
            JFunctionConverted c = (JFunctionConverted) invokable;
            JConverter[] argConverters = c.getArgConverters();
            JEvaluable[] args2 = new JEvaluable[args.length];
            for (int i = 0; i < args.length; i++) {
                if (argConverters != null && argConverters[i] != null) {
                    args2[i] = new JEvaluableConverter(argConverters[i], args[i]);
                } else {
                    args2[i] = args[i];
                }
            }
            StringPrec s = onInvokable(node, base, c.getOther(), args2, cuctx, path.append(node));
            if (c.getResultConverter() != null) {
                s = Convert_ToString(c.getResultConverter(), s, cuctx, path.append(node));
            }
            return s;
        } else if (invokable instanceof JMethodInvocationFunction) {
            return onInvokable(node, base, ((JMethodInvocationFunction) invokable).getMethod(), args, cuctx, path);
        } else if (invokable instanceof JMethod) {
            JMethod m = (JMethod) invokable;
            StringBuilder sb = new StringBuilder();
            JType t = m.getDeclaringType();
            if (m.isStatic() && t.getName().equals(HJavaDefaultOperators.class.getName())) {
                switch (m.getName()) {
                    case "neg": {
                        if (args.length == 1) {
                            return unop("-", 14, JEvaluatable_ToString(args[0], cuctx, path.append(node)));
                        }
                        break;
                    }
                    case "plus": {
                        if (args.length == 2) {
                            return binop("+",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "minus": {
                        if (args.length == 2) {
                            return binop("-",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "mul": {
                        if (args.length == 2) {
                            return binop("*",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "div": {
                        if (args.length == 2) {
                            return binop("/",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "rem": {
                        if (args.length == 2 && m.getSignature().argType(0).isPrimitive()) {
                            return binop("%",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "amp": {
                        if (args.length == 2) {
                            return binop("&",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "pipe": {
                        if (args.length == 2) {
                            return binop("|",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "in": {
                        if (args.length == 2) {
                            return new StringPrec(cuctx.nameWithImports(m.getDeclaringType()) + ".in("
                                    + JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/) + ", "
                                    + JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/) + ")");
                        }
                        break;
                    }
                    case "pow": {
                        if (args.length == 2) {
                            return new StringPrec(cuctx.nameWithImports(m.getDeclaringType()) + ".pow("
                                    + JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/) + ", "
                                    + JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/) + ")");
                        }
                        break;
                    }
                    case "xor": {
                        if (args.length == 2) {
                            return binop("^",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "ltlt": {
                        if (args.length == 2) {
                            return binop("<<",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "gtgt": {
                        if (args.length == 2) {
                            return binop(">>",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "gtgtgt": {
                        if (args.length == 2) {
                            return binop(">>>",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "and": {
                        if (args.length == 2) {
                            return binop("&&",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                    case "or": {
                        if (args.length == 2) {
                            return binop("||",
                                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
                            );
                        }
                        break;
                    }
                }
                throw new JParseException("Unsupported");

            } else {
                if (m.isStatic()) {
                    boolean doPrint = true;
                    if (m.getDeclaringType().getName().equals("net.hl.lang.HDefaults")) {
                        if (staticStdDefaults) {
                            cuctx.nameWithImports(t, true);
                            doPrint = false;
                        }
                    } else if (m.getDeclaringType().getName().startsWith("net.hl.lang.ext.")) {
                        if (staticStdImportExtensions) {
                            cuctx.nameWithImports(t, true);
                            doPrint = true;
                        }
                    }
                    if (doPrint) {
                        sb.append(cuctx.nameWithImports(t));
                        sb.append(".");
                    }
                } else {
                    if (base != null) {
                        sb.append(nodeToString(base, cuctx, path));
                        sb.append(".");
                    }
                }
                sb.append(m.getName());
                sb.append("(");
                for (int i = 0; i < args.length; i++) {
                    JEvaluable jEvaluable = args[i];
                    if (i > 0) {
                        sb.append(",");
                    }
                    if (args.length == 1 && m.isStatic() && m.getDeclaringType().getName().equals("net.hl.lang.HDefaults")
                            && (m.getName().equals("println") || m.getName().equals("print")) && isObjectArray(jEvaluable)) {
                        // println(String[]) would otherwise bind to the varargs overload and print the items one after the other
                        sb.append("(Object) ");
                    }
                    sb.append(JEvaluatable_ToString(jEvaluable, cuctx, path/*.append(node)*/));
                }
                sb.append(")");
                return new StringPrec(sb.toString());
            }
        } else if (invokable instanceof JConstructor) {
            JConstructor m = (JConstructor) invokable;
            StringBuilder sb = new StringBuilder();
            JType t = m.getDeclaringType();
            sb.append("new ");
            sb.append(cuctx.nameWithImports(t));
            if (!t.isParametrizedType() && t.getTypeParameters().length > 0) {
                // `new ArrayList()` assigned to a List<String>: let javac infer the arguments
                sb.append("<>");
            }
            sb.append("(");
            for (int i = 0; i < args.length; i++) {
                JEvaluable jEvaluable = args[i];
                if (i > 0) {
                    sb.append(",");
                }
                sb.append(JEvaluatable_ToString(jEvaluable, cuctx, path/*.append(node)*/));
            }
            sb.append(")");
            return new StringPrec(sb.toString());
        } else if (invokable instanceof StrictEqualsInvokable) {
            return new StringPrec("net.hl.lang.HDefaults.identical(" + JEvaluatable_ToString(args[0], cuctx, path) + ", "
                    + JEvaluatable_ToString(args[1], cuctx, path) + ")");
        } else if (invokable instanceof StrictNotEqualsInvokable) {
            return new StringPrec("!net.hl.lang.HDefaults.identical(" + JEvaluatable_ToString(args[0], cuctx, path) + ", "
                    + JEvaluatable_ToString(args[1], cuctx, path) + ")", 14);
        } else if (invokable instanceof PrimitiveEqualsInvokable) {
            return binop("==",
                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
            );
        } else if (invokable instanceof PrimitiveNotEqualsInvokable) {
            return binop("!=",
                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
            );
        } else if ((invokable instanceof SafeEqualsInvokable)) {
            String obs = cuctx.nameWithImports(cuctx.types().forName(Objects.class.getName()));
            return new StringPrec(obs + ".deepEquals(" + JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/) + ","
                    + "" + JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/) + ")");
        } else if (invokable instanceof SafeNotEqualsInvokable) {
            String obs = cuctx.nameWithImports(cuctx.types().forName(Objects.class.getName()));
            return new StringPrec("!" + obs + ".deepEquals(" + JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/) + ","
                    + "" + JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/) + ")", 14);
        } else if (invokable instanceof PrimitiveCompoundAssignInvokable) {
            // assignment has the lowest precedence and its left side is a variable: never parenthesised
            return new StringPrec(JEvaluatable_ToString(args[0], cuctx, path) + " "
                    + ((PrimitiveCompoundAssignInvokable) invokable).getOp() + " "
                    + JEvaluatable_ToString(args[1], cuctx, path), 1);
        } else if (invokable instanceof PrimitiveCompareInvokable) {
            return binop(((PrimitiveCompareInvokable) invokable).getOp(),
                    JEvaluatable_ToString(args[0], cuctx, path/*.append(node)*/),
                    JEvaluatable_ToString(args[1], cuctx, path/*.append(node)*/)
            );
        } else if (invokable instanceof CompareToGreaterEqualsThanInvokable) {
            return new StringPrec(JEvaluatable_ToString(args[0], cuctx, path) + ">=" + JEvaluatable_ToString(args[1], cuctx, path), 9);
        } else if (invokable instanceof CompareToGreaterThanInvokable) {
            return new StringPrec(JEvaluatable_ToString(args[0], cuctx, path) + ">" + JEvaluatable_ToString(args[1], cuctx, path), 9);
        } else if (invokable instanceof CompareToLessEqualsThanInvokable) {
            return new StringPrec(JEvaluatable_ToString(args[0], cuctx, path) + "<=" + JEvaluatable_ToString(args[1], cuctx, path), 9);
        } else if (invokable instanceof CompareToLessThanInvokable) {
            return new StringPrec(JEvaluatable_ToString(args[0], cuctx, path) + "<" + JEvaluatable_ToString(args[1], cuctx, path), 9);
        } else {
            throw new IllegalArgumentException("Unsupported Invokable " + invokable.getClass().getSimpleName());
        }
    }

    private StringPrec onLiteral(HNLiteral node, HGenCompilationUnitContext cuctx, JNodePath path) {
        Object v = node.getValue();
        HNode ae = node.getAssociatedExpression();
        if (ae == null) {
            return JLiteralValue_ToString(v, cuctx, path.append(node));
        } else {
            return nodeToString(ae, cuctx, path);
        }
    }

    /** true when a supertype declares a method of the same name and arity whose return type is a type variable (so the override must return a box) */
    private static boolean overridesGenericReturn(HNDeclareType owner, HNDeclareInvokable node) {
        if (node.getArguments() == null) {
            return false;
        }
        java.util.ArrayDeque<JType> queue = new java.util.ArrayDeque<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (HNExtends ex : owner.getExtends()) {
            JType p = HNElementType.get(ex).getValue();
            if (p != null) {
                queue.add(p);
            }
        }
        while (!queue.isEmpty()) {
            JType t = queue.poll();
            if (t == null || !seen.add(t.getName())) {
                continue;
            }
            JType raw = t.getRawType() == null ? t : t.getRawType();
            for (JMethod m : raw.getDeclaredMethods(node.getName())) {
                if (m.getArgTypes().length == node.getArguments().size() && m.getGenericReturnType() instanceof JTypeVariable) {
                    return true;
                }
            }
            queue.addAll(java.util.Arrays.asList(t.getParents()));
        }
        return false;
    }

    /** the type arguments of a supertype as written; a primitive name is its box (`Int` is `Integer`) */
    private static String javaTypeArguments(String written) {
        if (written == null) {
            return "";
        }
        return written.replaceAll("\\bint\\b", "Integer").replaceAll("\\blong\\b", "Long").replaceAll("\\bdouble\\b", "Double")
                .replaceAll("\\bboolean\\b", "Boolean").replaceAll("\\bfloat\\b", "Float").replaceAll("\\bchar\\b", "Character")
                .replaceAll("\\bbyte\\b", "Byte").replaceAll("\\bshort\\b", "Short");
    }

    /** {@code <T, U extends Number> } of a generic method (with a trailing space), or the empty string */
    private String methodTypeParameters(HNDeclareInvokable node, HGenCompilationUnitContext cuctx) {
        JInvokable inv = node.getInvokable();
        if (!(inv instanceof JMethod) || ((JMethod) inv).getTypeParameters().length == 0) {
            return "";
        }
        JTypeVariable[] vars = ((JMethod) inv).getTypeParameters();
        StringBuilder sb = new StringBuilder("<");
        for (int i = 0; i < vars.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(vars[i].getName());
            JType[] ub = vars[i].upperBounds();
            if (ub != null && ub.length > 0 && !JTypeUtils.isObjectType(ub[0])) {
                sb.append(" extends ");
                for (int k = 0; k < ub.length; k++) {
                    sb.append(k > 0 ? " & " : "").append(cuctx.nameWithImports(ub[k]));
                }
            }
        }
        return sb.append("> ").toString();
    }

    private StringPrec onDeclareInvokable(HNDeclareInvokable node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append(beforeMethod());
        sb.append(onAnnotationsList(node, cuctx, path));
        if (node.getInvokableType() == HLInvokableType.CLASS_INIT) {
            //this is a static bloc!
            HNBlock jb = null;
            sb.setLength(0);// a static initializer has no modifiers but its own `static`
            sb.append(beforeMethod()).append("static");
            if (node.isImmediateBody()) {
                if (node.getBody() != null && !(node.getBody() instanceof HNBlock)) {
                    jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{node.getBody()}, node.getBody().getStartToken(), node.getBody().getEndToken());
                } else if (node.getBody() == null) {
                    JToken aFalse = JTokenUtils.createKeywordToken("false");
                    jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{new HNLiteral(false, aFalse)}, aFalse, aFalse);
                }
            } else {
                jb = (HNBlock) node.getBody();
            }
            sb.append(onBlock(jb, cuctx, false, true, node.isSetUserObject("javagen.injectRunModule"), path.append(node)));
        } else if (node.getInvokableType() == HLInvokableType.INSTANCE_INIT) {
            //this is a static bloc!
            HNBlock jb = null;
            if (node.isImmediateBody()) {
                if (node.getBody() != null && !(node.getBody() instanceof HNBlock)) {
                    jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{node.getBody()}, node.getBody().getStartToken(), node.getBody().getEndToken());
                } else if (node.getBody() == null) {
                    JToken aFalse = JTokenUtils.createKeywordToken("false");
                    jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{new HNLiteral(false, aFalse)}, aFalse, aFalse);
                }
            } else {
                jb = (HNBlock) node.getBody();
            }
            sb.append(onBlock(jb, cuctx, false, true, node.isSetUserObject("javagen.injectRunModule"), path.append(node)));
        } else {
            //if constructor
            //  sb.append(node.getConstructor().declaringType().simpleName());
            if (!node.isConstr()) {
                JNode owner = node.getParentNode();
                while (owner != null && !(owner instanceof HNDeclareType)) {
                    owner = owner.getParentNode();
                }
                if (owner != null && "interface".equals(((HNDeclareType) owner).getGenType())
                        && node.getBody() != null && !node.getModifierKeys().contains("static")) {
                    // an interface method with a body is a default method
                    sb.append("default ");
                }
                sb.append(methodTypeParameters(node, cuctx));
                JType declaredReturn = node.getReturnType();
                if (declaredReturn != null && declaredReturn.isPrimitive() && owner instanceof HNDeclareType
                        && overridesGenericReturn((HNDeclareType) owner, node)) {
                    declaredReturn = declaredReturn.boxed();// `fun Int num(Int v)` implementing `R num(Int v)` of `Visitor<Int>` returns Integer
                }
                sb.append(cuctx.nameWithImports(declaredReturn));
                sb.append(" ");
                sb.append(node.getName());
            } else {
                sb.append(node.getDeclaringType().getName());
            }
            sb.append("(");
            List<HNDeclareIdentifier> arguments = node.getArguments();
            StringBuilder prologue = new StringBuilder();
            for (int i = 0; i < arguments.size(); i++) {
                HNDeclareIdentifier argument = arguments.get(i);
                if (i > 0) {
                    sb.append(", ");
                }
                if (argument.isVarArg() || argument.getIdentifierTypeNode().getTypename().isVarArg()) {
                    JType identifierType = argument.getIdentifierType();
                    sb.append(cuctx.nameWithImports(identifierType.componentType()));
                    sb.append("...");
                } else {
                    sb.append(cuctx.nameWithImports(argument.getIdentifierType()));
                }
                sb.append(" ");
                String identifierName = HNodeUtils.flattenNames(argument.getIdentifierToken())[0];
                if (isBoxed(argument)) {
                    // captured and assigned: the parameter arrives under another name and the body starts by putting it in its cell
                    sb.append(identifierName).append("$p");
                    JType boxedType = argument.getIdentifierType().isPrimitive() ? argument.getIdentifierType().boxed() : argument.getIdentifierType();
                    prologue.append("\nfinal net.hl.lang.Cell<").append(cuctx.nameWithImports(boxedType)).append("> ").append(identifierName)
                            .append(" = new net.hl.lang.Cell<>(").append(identifierName).append("$p);");
                } else {
                    sb.append(identifierName);
                }
            }
            sb.append(")");
            methodBodyPrologue = prologue.length() == 0 ? null : prologue.toString();
            if ("runModule".equals(node.getName()) || "main".equals(node.getName()) || node.isSetUserObject("javagen.injectRunModule")) {
                // the top-level code of a module may call anything that throws a checked exception
                sb.append(" throws Exception");
            }
            // no body: an abstract method, or an interface method (`fun double area();`)
            if (node.getModifierKeys().contains("abstract") || (node.getBody() == null && !node.isImmediateBody())) {
                sb.append(";\n");
            } else {
                HNBlock jb = null;
                if (node.isImmediateBody()) {
                    if (node.getBody() != null && !(node.getBody() instanceof HNBlock)) {
                        jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{node.getBody()}, node.getBody().getStartToken(), node.getBody().getEndToken());
                    } else if (node.getBody() == null) {
                        JToken aFalse = JTokenUtils.createKeywordToken("false");
                        jb = new HNBlock(HNBlock.BlocType.METHOD_BODY, new HNode[]{new HNLiteral(false, aFalse)}, aFalse, aFalse);
                    } else {
                        jb = (HNBlock) node.getBody();
                    }
                } else {
                    jb = (HNBlock) node.getBody();
                }
                boolean withReturn
                        = !node.isConstructor()
                        && node.getInvokableType() != HLInvokableType.CONSTRUCTOR
                        && node.getInvokableType() != HLInvokableType.MAIN_CONSTRUCTOR
                        && !node.getReturnType().getName().equals("void");
                sb.append(onBlock(jb, cuctx, withReturn, true, node.isSetUserObject("javagen.injectRunModule"), path.append(node)));
            }
        }
        return new StringPrec(sb.toString());
    }

    private String onAnnotationsList(HNode node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        for (HNAnnotationCall annotation : node.getAnnotations()) {
            if (HNodeUtils.isLanguageMarker(annotation)) {
                continue; // a language marker (@inline, @construct), not a Java annotation
            }
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(nodeToString(annotation, cuctx, path.append(node)));
        }
        if (sb.length() > 0) {
            sb.append("\n");
        }
        for (String modifierKey : node.getModifierKeys()) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(modifierKey);
        }
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
            sb.append(" ");
        }
        return sb.toString();
    }

    private StringPrec onDeclareIdentifier(HNDeclareIdentifier node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append(beforedDeclareIDentifier());
        sb.append(onAnnotationsList(node, cuctx, path));
        if (isBoxed(node)) {
            // captured and assigned: the variable is a cell, `n.value` everywhere
            JType boxedType = node.getIdentifierType().isPrimitive() ? node.getIdentifierType().boxed() : node.getIdentifierType();
            String cell = "net.hl.lang.Cell<" + cuctx.nameWithImports(boxedType) + ">";
            HNode init = node.getInitValue();
            return new StringPrec("final " + cell + " " + inlName(HNodeUtils.flattenNames(node.getIdentifierToken())[0]) + " = new net.hl.lang.Cell<>("
                    + (init == null ? "null" : valueFor(init, node.getIdentifierType(), cuctx, path.append(node))) + ");");
        }
        sb.append(cuctx.nameWithImports(node.getIdentifierType()));
        sb.append(" ");
        String[] identifierNames = HNodeUtils.flattenNames(node.getIdentifierToken());
        for (int i = 0; i < identifierNames.length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            String identifierName = identifierNames[i];
            sb.append(inlName(identifierName));
        }
        HNode dv = node.getInitValue();
        if (dv != null && !lateInitFields.contains(node) /*&& !cuctx.isModuleClass()*/) {
            String[] expansion = isLocalStatement(node)
                    ? valueExpansion(dv, cuctx.nameWithImports(node.getIdentifierType()), cuctx, path.append(node)) : null;
            sb.append("=");
            sb.append(expansion != null ? expansion[1] : valueFor(dv, node.getIdentifierType(), cuctx, path.append(node)));
            if (expansion != null) {
                sb.append(";");
                return new StringPrec(expansion[0] + "\n" + sb);
            }
        }
        sb.append(";");
        return new StringPrec(sb.toString());
    }

    /** statements a method body starts with (the cells of its boxed parameters), consumed by the next method body printed */
    private String methodBodyPrologue;

    public StringPrec onBlock(HNBlock node, HGenCompilationUnitContext cuctx, boolean withReturn, boolean withTryCatch, boolean injectRunModule, JNodePath path) {
        String prologueNow = node.getBlocType() == HNBlock.BlocType.METHOD_BODY ? methodBodyPrologue : null;
        if (prologueNow != null) {
            methodBodyPrologue = null;
        }
        StringBuilder sb = new StringBuilder();
        if (node.getBlocType() == HNBlock.BlocType.STATIC_INITIALIZER) {
            sb.append("static ");
        }
        sb.append("{");
        if (injectRunModule) {
            sb.append("\n");
            sb.append(indent("runModule();"));
        }
        StringBuilder sb2 = new StringBuilder();
        if (prologueNow != null) {
            sb2.append("\n").append(indent(prologueNow.substring(1)));
        }
        for (HNode statement : node.getStatements()) {
            sb2.append("\n");
            sb2.append(indent(nodeToStatementString(statement, cuctx, path.append(node)).toString()));
        }
        if (false && withTryCatch) {
            sb.append("\n");
            sb.append(indent(toCatchChecked(new StringPrec(sb2.toString()))));
        } else {
            sb.append(sb2);
        }
//        if (withReturn) {
//            sb.append("\n");
//            sb.append(indent(blockWithReturnString(node.getRunnableBlock(), cuctx, path.append(node)).toString()));
//        } else {
//            sb.append("\n");
//            String s1 = nodeArrayToString(node.getRunnableBlock(), ";\n", cuctx, path.append(node)).toString();
//            String s2 = indent(s1);
//            sb.append(s2);
//        }
        sb.append("\n}");
        return new StringPrec(sb.toString());
    }

    /**
     * {@code class Point(int x,int y)}: one public field per parameter and the constructor that assigns
     * them. A parameter with a default value ({@code int y=0}) also yields the shorter constructors that
     * supply it, so {@code Point(3)} and {@code Point(3,4)} both exist.
     */
    /** {@code <T, U extends Number>} of a generic class, or the empty string */
    private String typeParametersDeclaration(HNDeclareType node, HGenCompilationUnitContext cuctx) {
        JType jt = node.getjType() != null ? node.getjType() : cuctx.types().forNameOrNull(node.getFullName());
        if (jt == null || jt.getTypeParameters().length == 0 || node.getTypeParameters().length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder("<");
        JTypeVariable[] vars = jt.getTypeParameters();
        for (int i = 0; i < vars.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(vars[i].getName());
            JType[] ub = vars[i].upperBounds();
            if (ub != null && ub.length > 0 && !JTypeUtils.isObjectType(ub[0])) {
                sb.append(" extends ");
                for (int k = 0; k < ub.length; k++) {
                    sb.append(k > 0 ? " & " : "").append(cuctx.nameWithImports(ub[k]));
                }
            }
        }
        return sb.append(">").toString();
    }

    /** instance fields of a class with constructor-only parameters: their initializers run in the constructor, where those parameters are visible */
    private final java.util.Set<HNDeclareIdentifier> lateInitFields = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final java.util.Map<HNDeclareType, java.util.List<String>> lateInits = new java.util.IdentityHashMap<>();

    private String primaryConstructor(HNDeclareType node, HGenCompilationUnitContext cuctx, JNodePath path) {
        List<HNDeclareIdentifier> args = node.getMainConstructorArgs();
        if (args != null && args.isEmpty() && !"interface".equals(node.getGenType()) && !"enum".equals(node.getGenType())) {
            // `type class Twice() : Step("twice")`: the empty primary constructor still calls the parent's
            for (HNExtends ex : node.getExtends()) {
                if (!ex.getArguments().isEmpty()) {
                    StringBuilder sc = new StringBuilder("\n  super(");
                    for (int i = 0; i < ex.getArguments().size(); i++) {
                        HNode arg = ex.getArguments().get(i);
                        sc.append(i > 0 ? ", " : "").append(arg instanceof HNIdentifier ? ((HNIdentifier) arg).getName()
                                : nodeToString(arg, cuctx, path.append(node)).toString());
                    }
                    return "\n" + indent("public " + node.getName() + "(){" + sc + ");\n}");
                }
            }
        }
        if (args == null || args.isEmpty() || "interface".equals(node.getGenType())) {
            return "";
        }
        int n = args.size();
        String[] names = new String[n];
        String[] types = new String[n];
        String[] defaults = new String[n];
        boolean[] isField = new boolean[n];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            HNDeclareIdentifier a = args.get(i);
            names[i] = HNodeUtils.flattenNames(a.getIdentifierToken())[0];
            types[i] = cuctx.nameWithImports(a.getIdentifierType());
            defaults[i] = a.getInitValue() == null ? null : nodeToString(a.getInitValue(), cuctx, path.append(node)).toString();
            // v1: an unmarked primary parameter is constructor-only; the dialect front end tags it `@ctorparam`
            isField[i] = !hasMarker(a, "ctorparam");
            if (isField[i]) {
                sb.append("\n").append(indent("public " + (hasMarker(a, "final") ? "final " : "") + types[i] + " " + names[i] + ";"));
            }
        }
        // the superclass call: `type class P(String id) : E(id)` runs `super(id)` first
        String superCall = "";
        for (HNExtends ex : node.getExtends()) {
            if (!ex.getArguments().isEmpty()) {
                StringBuilder sc = new StringBuilder("\n  super(");
                for (int i = 0; i < ex.getArguments().size(); i++) {
                    HNode arg = ex.getArguments().get(i);
                    sc.append(i > 0 ? ", " : "").append(arg instanceof HNIdentifier ? ((HNIdentifier) arg).getName()
                            : nodeToString(arg, cuctx, path.append(node)).toString());
                }
                superCall = sc.append(");").toString();
            }
        }
        // constructors the class body declares itself win over a generated overload of the same shape
        java.util.Set<String> explicit = new java.util.HashSet<>();
        if (node.getBody() instanceof HNBlock) {
            for (HNDeclareInvokable inv : ((HNBlock) node.getBody()).findDeclaredInvokables()) {
                if (inv.isConstr() && inv.getArguments() != null) {
                    StringBuilder sig = new StringBuilder();
                    for (HNDeclareIdentifier ia : inv.getArguments()) {
                        sig.append(ia.getIdentifierType() == null ? "?" : cuctx.nameWithImports(ia.getIdentifierType())).append(',');
                    }
                    explicit.add(sig.toString());
                }
            }
        }
        int required = n;
        while (required > 0 && defaults[required - 1] != null) {
            required--;
        }
        for (int k = n; k >= required; k--) {
            StringBuilder shape = new StringBuilder();
            for (int i = 0; i < k; i++) {
                shape.append(types[i]).append(',');
            }
            if (k < n && explicit.contains(shape.toString())) {
                continue;
            }
            StringBuilder c = new StringBuilder(("enum".equals(node.getGenType()) ? "" : "public ") + node.getName() + "(");
            for (int i = 0; i < k; i++) {
                c.append(i > 0 ? ", " : "").append(types[i]).append(" ").append(names[i]);
            }
            c.append("){");
            if (k == n) {
                c.append(superCall);
                for (int i = 0; i < n; i++) {
                    if (isField[i]) {
                        c.append("\n  this.").append(names[i]).append(" = ").append(names[i]).append(";");
                    }
                }
                for (String late : lateInits.getOrDefault(node, java.util.Collections.emptyList())) {
                    c.append("\n  ").append(late);
                }
            } else {
                c.append("\n  this(");
                for (int i = 0; i < n; i++) {
                    c.append(i > 0 ? ", " : "").append(i < k ? names[i] : defaults[i]);
                }
                c.append(");");
            }
            c.append("\n}");
            sb.append("\n").append(indent(c.toString()));
        }
        return sb.toString();
    }

    private static boolean hasMarker(HNode node, String marker) {
        for (HNAnnotationCall a : node.getAnnotations()) {
            if (a.getName() instanceof HNTypeToken && marker.equals(((HNTypeToken) a.getName()).getTypenameOrVar().name())) {
                return true;
            }
        }
        return false;
    }

    /** `(args)` of an enum constant: the arguments of the constructor call it was written as, or nothing */
    private String enumArguments(HNDeclareIdentifier constant, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNode init = constant.getInitValue() instanceof HNode ? (HNode) constant.getInitValue() : null;
        if (init instanceof HNAnonymousNew) {
            // a constant with a body: `ADD(args) { members }`
            String text = onAnonymousNew((HNAnonymousNew) init, cuctx, path).toString();
            return text.substring(text.indexOf('('));
        }
        if (init instanceof net.hl.compiler.ast.extra.HXNew && ((net.hl.compiler.ast.extra.HXNew) init).getArgs().length > 0) {
            HNode[] args = ((net.hl.compiler.ast.extra.HXNew) init).getArgs();
            StringBuilder sb = new StringBuilder("(");
            for (int i = 0; i < args.length; i++) {
                sb.append(i > 0 ? ", " : "").append(nodeToString(args[i], cuctx, path));
            }
            return sb.append(")").toString();
        }
        return "";
    }

    public StringPrec onDeclareType(HNDeclareType node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append(beforeClass());
        String classAnnotations = onAnnotationsList(node, cuctx, path).toString();
        if (localTypeDecls.contains(node)) {
            classAnnotations = classAnnotations.replaceAll("\\b(public|private|protected|static)\\s+", "");// a local class has no access modifier
        }
        sb.append(classAnnotations);
        boolean asRecord = "record".equals(node.getGenType());
        sb.append(asRecord ? "record" : node.getGenType());
        sb.append(" ");
        sb.append(node.getName());
        sb.append(typeParametersDeclaration(node, cuctx));
        if (asRecord) {
            sb.append(recordComponents(node, cuctx, path));
        }
        List<HNExtends> allExtends = node.getExtends();
        boolean javaInterface = "interface".equals(node.getGenType());
        boolean isEnum = "enum".equals(node.getGenType());
        List<String> superClass = new ArrayList<>();
        List<String> superInterfaces = new ArrayList<>();
                for (HNExtends hnExtends : allExtends) {
            JType parent = HNElementType.get(hnExtends).getValue();
            String name = cuctx.nameWithImports(parent) + javaTypeArguments(hnExtends.getTypeArguments());
            if (isEnum && "java.lang.Enum".equals(parent.getRawType() == null ? parent.getName() : parent.getRawType().getName())) {
                continue;// every enum is one: Java says it itself
            }
            // a class has at most one superclass; everything that is an interface is implemented
            if (!javaInterface && !parent.isInterface() && superClass.isEmpty()) {
                // HL has no checked exceptions (a body rethrows them wrapped), so a user exception derives from the unchecked one: `catch (MyError e)`
                // then catches what `throw MyError()` threw, and javac does not ask for a `throws`
                superClass.add("java.lang.Exception".equals(parent.getName()) ? "RuntimeException" : name);
            } else {
                superInterfaces.add(name);
            }
        }
        if (!superClass.isEmpty()) {
            sb.append(" extends ").append(superClass.get(0));
        }
        if (!superInterfaces.isEmpty()) {
            sb.append(javaInterface ? " extends " : " implements ").append(String.join(", ", superInterfaces));
        }
        sb.append("{");
        HNode b = node.getBody();
        if (isEnum) {
            // the constants come first, then `;`: `A, B("x");`
            StringBuilder constants = new StringBuilder();
            if (b instanceof HNBlock) {
                for (HNode object : ((HNBlock) b).getStatements()) {
                    if (object instanceof HNDeclareIdentifier && hasMarker(object, "enumconstant")) {
                        HNDeclareIdentifier c = (HNDeclareIdentifier) object;
                        constants.append(constants.length() > 0 ? ",\n" : "").append(indent(
                                ((HNDeclareTokenIdentifier) c.getIdentifierToken()).getName() + enumArguments(c, cuctx, path.append(node))));
                    }
                }
            }
            sb.append("\n").append(constants).append(";");
        }
        if (node.getMainConstructorArgs() != null && b instanceof HNBlock) {
            boolean ctorOnly = false;
            java.util.List<String> argNames = new java.util.ArrayList<>();
            for (HNDeclareIdentifier a : node.getMainConstructorArgs()) {
                ctorOnly |= hasMarker(a, "ctorparam");
                argNames.add(HNodeUtils.flattenNames(a.getIdentifierToken())[0]);
            }
            // a Java field initializer runs before the constructor assigns the parameters: an initializer that reads one of them (`var Int[h][w] cells`)
            // moves into the constructor, and so does every initializer when a parameter is constructor-only
            java.util.regex.Pattern reads = argNames.isEmpty() ? null
                    : java.util.regex.Pattern.compile("(?<![\\w$.])(" + String.join("|", argNames) + ")(?![\\w$])");
            java.util.List<String> late = new java.util.ArrayList<>();
            for (HNode object : ((HNBlock) b).getStatements()) {
                if (object instanceof HNDeclareIdentifier) {
                    HNDeclareIdentifier d = (HNDeclareIdentifier) object;
                    if (d.getInitValue() != null && !d.isStatic() && !hasMarker(d, "enumconstant") && d.getIdentifierType() != null
                            && HNodeUtils.flattenNames(d.getIdentifierToken()).length == 1) {
                        String init = valueFor(d.getInitValue(), d.getIdentifierType(), cuctx, path.append(node)).toString();
                        if (ctorOnly || reads != null && reads.matcher(init).find()) {
                            late.add(HNodeUtils.flattenNames(d.getIdentifierToken())[0] + " = " + init + ";");
                            lateInitFields.add(d);
                        }
                    }
                }
            }
            if (!late.isEmpty()) {
                lateInits.put(node, late);
            }
        }
        if (asRecord) {
            sb.append(recordConstructors(node, cuctx, path));
        } else {
            sb.append(primaryConstructor(node, cuctx, path));
        }

        if (b == null) {

        } else if (b instanceof HNBlock) {
            for (HNode object : ((HNBlock) b).getStatements()) {
                if (isEnum && (hasMarker(object, "enumconstant") || hasMarker(object, "enumsynthetic"))) {
                    continue;
                }
                sb.append("\n").append(indent(nodeToString(object, cuctx, path.append(node))));
            }
        } else {
            sb.append("\n").append(indent(nodeToString(b, cuctx, path.append(node))));
        }
        sb.append("\n}");

        return new StringPrec(sb.toString());
    }

    /** `(long cents, String currency)`: the components of the record a `@value` type is */
    private String recordComponents(HNDeclareType node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder("(");
        List<HNDeclareIdentifier> args = node.getMainConstructorArgs();
        if (args != null) {
            for (int i = 0; i < args.size(); i++) {
                sb.append(i > 0 ? ", " : "").append(cuctx.nameWithImports(args.get(i).getIdentifierType())).append(" ")
                        .append(HNodeUtils.flattenNames(args.get(i).getIdentifierToken())[0]);
            }
        }
        return sb.append(")").toString();
    }

    /** the overloads for the defaults of the primary parameters of a record: `Pt(Int x, Int y = 0)` also gives `Pt(Int x)` */
    private String recordConstructors(HNDeclareType node, HGenCompilationUnitContext cuctx, JNodePath path) {
        List<HNDeclareIdentifier> args = node.getMainConstructorArgs();
        if (args == null || args.isEmpty()) {
            return "";
        }
        int n = args.size();
        int required = n;
        while (required > 0 && args.get(required - 1).getInitValue() != null) {
            required--;
        }
        StringBuilder sb = new StringBuilder();
        for (int k = n - 1; k >= required; k--) {
            StringBuilder params = new StringBuilder();
            StringBuilder call = new StringBuilder();
            for (int i = 0; i < n; i++) {
                String name = HNodeUtils.flattenNames(args.get(i).getIdentifierToken())[0];
                if (i < k) {
                    params.append(params.length() > 0 ? ", " : "").append(cuctx.nameWithImports(args.get(i).getIdentifierType())).append(" ").append(name);
                    call.append(i > 0 ? ", " : "").append(name);
                } else {
                    call.append(i > 0 ? ", " : "").append(nodeToString(args.get(i).getInitValue(), cuctx, path.append(node)));
                }
            }
            sb.append("\n").append(indent("public " + node.getName() + "(" + params + ") { this(" + call + "); }"));
        }
        return sb.toString();
    }

    /** `new T(args) { members }`: printed in place as a Java anonymous class, so that javac does the capturing, `Outer.this` and the naming */
    private StringPrec onAnonymousNew(HNAnonymousNew node, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNDeclareType d = node.getDeclaration();
        HNExtends ex = d.getExtends().get(0);
        JType parent = HNElementType.get(ex).getValue();
        StringBuilder sb = new StringBuilder("new ").append(cuctx.nameWithImports(parent)).append(javaTypeArguments(ex.getTypeArguments())).append("(");
        for (int i = 0; i < ex.getArguments().size(); i++) {
            sb.append(i > 0 ? ", " : "").append(nodeToString(ex.getArguments().get(i), cuctx, path.append(node)));
        }
        sb.append(") {");
        HNode b = d.getBody();
        if (b instanceof HNBlock) {
            for (HNode object : ((HNBlock) b).getStatements()) {
                sb.append("\n").append(indent(nodeToString(object, cuctx, path.append(node).append(d))));
            }
        }
        sb.append("\n}");
        return new StringPrec(sb.toString(), 16);
    }

    private StringPrec toCatchChecked(StringPrec s) {
        StringBuilder sb = new StringBuilder("try{\n");
        sb.append(indent(s));
        sb.append("\n}catch(RuntimeException $e){");
        sb.append("\n  throw $e;");
        sb.append("\n}catch(Exception $e){");
        sb.append("\n  throw new RuntimeException($e);");
        sb.append("\n}");
        return new StringPrec(sb.toString());
    }

    private StringPrec onOpDot(HNOpDot node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            List<JNode> args=new ArrayList<>();
//            args.add(node.getLeft());
//            args.add(node.getRight());
//            return onElementInvokable(node, args.toArray(new HNode[0]), cuctx, path);
//        }
        if (!node.isNullableInstance()
                && !node.isUncheckedMember()) {
            // the dot and its right operand share one element, and so one implicit conversion: it is applied once, around the dot
            HNode right = node.getRight();
            String rightText = right.getElement() != null && right.getElement() == node.getElement()
                    ? nodeToString0(right, cuctx, path.append(node)).toString()
                    : nodeToString(right, cuctx, path.append(node)).toString();
            return new StringPrec(
                    nodeToString(node.getLeft(), cuctx, path.append(node))
                    + "."
                    + rightText + (isRecordComponent(right, cuctx) ? "()" : "")
            );
        } else {
            throw new JFixMeLaterException();
        }
    }

    /** `m.cents` where `m` is a `@value` type: a record keeps its components private, the accessor is the way in */
    private boolean isRecordComponent(HNode right, HGenCompilationUnitContext cuctx) {
        if (right == null || !(right.getElement() instanceof net.hl.compiler.core.elements.HNElementField)) {
            return false;
        }
        JField f = ((net.hl.compiler.core.elements.HNElementField) right.getElement()).getField();
        if (f == null || f.isStatic() || f.getDeclaringType() == null) {
            return false;
        }
        return net.hl.compiler.ext.engine.HRecordTypes.isRecord(f.getDeclaringType().getName());
    }

    private StringPrec onParsPostfix(HNParsPostfix node, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (node.getLeft() instanceof HNSuper || node.getLeft() instanceof HNThis) {
            // super(args) / this(args) of a constructor
            StringBuilder sb = new StringBuilder(nodeToString(node.getLeft(), cuctx, path).toString()).append("(");
            for (int i = 0; i < node.getRight().size(); i++) {
                sb.append(i > 0 ? "," : "").append(nodeToString(node.getRight().get(i), cuctx, path));
            }
            return new StringPrec(sb.append(")").toString());
        }
        if (true) {
            throw new IllegalArgumentException("Unsupported postfix");
        }
//        if (HNodeUtils.isElementInvokable(node)) {
//            List<JNode> args=new ArrayList<>();
//            args.add(node.getLeft());
//            args.addAll(node.getRight());
//            return onElementInvokable(node, args.toArray(new HNode[0]), cuctx, path);
//        }
        StringBuilder sb = new StringBuilder();
        sb.append(node.getLeft());
        sb.append("(");
        List<HNode> right = node.getRight();
        for (int i = 0; i < right.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(right.get(i));
        }
        sb.append(")");
        return new StringPrec(sb.toString());
    }

    private StringPrec onPars(HNPars node, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        sb.append("(");
        HNode[] right = node.getItems();
        for (int i = 0; i < right.length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(nodeToString(right[i], cuctx, path.append(node)));
        }
        sb.append(")");
        return new StringPrec(sb.toString());
    }

    /** an array literal {@code [a,b,c]}: a Java array creation of the element type the resolver inferred */
    private StringPrec onBrackets(HNBrackets node, HGenCompilationUnitContext cuctx, JNodePath path) {
        JType arrayType = node.getElement().getType();
        StringBuilder items = new StringBuilder();
        HNode[] itemNodes = node.getItems();
        for (int i = 0; i < itemNodes.length; i++) {
            if (i > 0) {
                items.append(",");
            }
            items.append(nodeToString(itemNodes[i], cuctx, path.append(node)));
        }
        JType component = arrayType.componentType();
        boolean genericComponent = component != null && (component.isParametrizedType() || component.isArray() && component.rootComponentType() != null
                && component.rootComponentType().isParametrizedType());
        if (genericComponent) {
            // Java forbids `new Tuple2<Integer,String>[]`: create the raw array and cast it to the generic array type
            JType raw = component.getRawType();
            String rawName = raw == null ? component.getSimpleName() : cuctx.nameWithImports(raw);
            if (component.isArray()) {
                rawName += component.getName().substring(rawName.lastIndexOf("]") + 1);
                int dims = 0;
                JType c = component;
                while (c != null && c.isArray()) {
                    dims++;
                    c = c.componentType();
                }
                rawName = raw == null ? component.getName().replaceAll("<[^>]*>", "").replaceAll(",", "") : rawName;
                StringBuilder arr = new StringBuilder(rawName);
                for (int d = 0; d < dims; d++) {
                    arr.append("[]");
                }
                rawName = arr.toString();
            }
            return new StringPrec("((" + cuctx.nameWithImports(arrayType) + ") new " + rawName + "[]{" + items + "})");
        }
        return new StringPrec("new " + cuctx.nameWithImports(arrayType) + "{" + items + "}");
    }

    private StringPrec onBracketsPostfix(HNBracketsPostfix node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            List<HNode> args=new ArrayList<>();
//            args.add(node.getLeft());
//            args.addAll(node.getRight());
//            return onElementInvokable(node, args.toArray(new HNode[0]), cuctx, path);
//        }
        StringBuilder sb = new StringBuilder();
        sb.append(nodeToString(node.getLeft(), cuctx, path.append(node)));
        List<HNode> right = node.getRight();
        // a[i,j] is not Java: one pair of brackets per index
        for (int i = 0; i < right.size(); i++) {
            sb.append("[");
            sb.append(nodeToString(right.get(i), cuctx, path.append(node)));
            sb.append("]");
        }
        return new StringPrec(sb.toString(), 16);
    }

    private StringPrec onOpBinaryCall(HNOpBinaryCall node, HGenCompilationUnitContext cuctx, JNodePath path) {
//        if (HNodeUtils.isElementInvokable(node)) {
//            List<JNode> args=new ArrayList<>();
//            args.add(node.getLeft());
//            args.add(node.getRight());
//            return onElementInvokable(node, args.toArray(new HNode[0]), cuctx, path);
//        }
        HNElement element = node.getElement();
        if (element != null) {
            switch (element.getKind()) {
                case METHOD: {
                    HNElementMethod m = (HNElementMethod) element;
                    JInvokable ik = m.getInvokable();
                    if (ik instanceof JMethod) {
                        JMethod jm = (JMethod) ik;
                        if (jm.getDeclaringType().getName().equals("net.hl.lang.ext.HJavaDefaultOperators")) {
                            //this is a standard operator
                            if (jm.getName().equals("pow") || jm.getName().equals("in") || jm.getName().equals("rem") && !jm.getSignature().argType(0).isPrimitive()) {
                                // power is a call (`^^`), and so is `%` on a string (formatting): neither is a Java operator
                                return new StringPrec(cuctx.nameWithImports(jm.getDeclaringType()) + "." + jm.getName() + "(" + nodeToString(node.getLeft(), cuctx, path.append(node))
                                        + ", " + nodeToString(node.getRight(), cuctx, path.append(node)) + ")", 16);
                            }
                            if ("java.lang.String".equals(jm.getReturnType().getName())) {
                                // a text `+`: an array shows its items like a list does (`[1,2]`), not as `[I@1b6d3586`
                                return binop(node.getName(), concatOperand(node.getLeft(), cuctx, path.append(node)), concatOperand(node.getRight(), cuctx, path.append(node)));
                            }
                            return binop(node.getName(), nodeToString(node.getLeft(), cuctx, path.append(node)), nodeToString(node.getRight(), cuctx, path.append(node)));
                        }
                    }
                    throw new JFixMeLaterException();
                }

            }
        }
        return binop(node.getName(), nodeToString(node.getLeft(), cuctx, path.append(node)), nodeToString(node.getRight(), cuctx, path.append(node)));
    }

    private boolean isReturn(HNode[] n) {
        for (int i = 0; i < n.length; i++) {
            if (isReturn(n[i])) {
                return true;
            }
        }
        return false;
    }

    public StringPrec blockWithReturnString(List<HNode> nodesList, HGenCompilationUnitContext cuctx, JNodePath path) {
        HNode[] nodes = nodesList.toArray(new HNode[0]);
        if (isReturn(nodes)) {
            return nodeArrayToString(nodes, ";\n", cuctx, path);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nodes.length; i++) {
            String s = nodeToString(nodes[i], cuctx, path).toString();
            if (i == nodes.length - 1) {
                s = "return " + s;
            }
            sb.append(s);
            if (!s.endsWith("}") && !s.endsWith(";")) {
                sb.append(";\n");
            }
        }
        return new StringPrec(sb.toString(), 0);
    }

    public StringPrec nodeArrayToString(List<HNode> nodes, String sep, HGenCompilationUnitContext cuctx, JNodePath path) {
        return nodeArrayToString(nodes.toArray(new HNode[0]), sep, cuctx, path);
    }

    public StringPrec nodeArrayToString(HNode[] nodes, String sep, HGenCompilationUnitContext cuctx, JNodePath path) {
        StringBuilder sb = new StringBuilder();
        if (sep.equals(";\n")) {
            int counter = 0;
            for (HNode node : nodes) {
                StringPrec s = nodeToString(node, cuctx, path);
                if (s != null && s.length() > 0) {
                    if (counter > 0) {
                        sb.append("\n");
                    }
                    sb.append(s);
                    if (!s.endsWith("}") && !s.endsWith(";")) {
                        sb.append(";");
                    }
                    counter++;
                }
            }
        } else {
            for (int i = 0; i < nodes.length; i++) {
                StringPrec s = nodeToString(nodes[i], cuctx, path);
                if (s != null) {
                    if (!sep.startsWith(";")) {
                        if (i > 0) {
                            sb.append(sep);
                        }
                    }
                    sb.append(s);
                    if (sep.startsWith(";")) {
                        if (s.length() > 0 && !s.endsWith("}") && !s.endsWith(";")) {
                            sb.append(sep);
                        }
                    }
                }
            }
        }
        return new StringPrec(sb.toString(), 0);
    }

    public String nextVar() {
        return "$" + nextNumber();
    }

    public int nextNumber() {
        return ++counter;
    }

    private boolean isReturn(HNode n) {
        return n.isExitContext();
    }

    public int getJavaBinaryOperatorPrecedence(String name) {
        return JOperatorPrecedences.getDefaultPrecedence(JOperator.infix(name));
    }

    private StringPrec onAnnotationCall(HNAnnotationCall hnAnnotationCall, HGenCompilationUnitContext cuctx, JNodePath path) {
        if (HNodeUtils.isModifierAnnotation(hnAnnotationCall)) {
            return new StringPrec(((HNTypeTokenSpecialAnnotation) hnAnnotationCall.getName()).getTypename().name());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("@");
        sb.append(nodeToString(hnAnnotationCall.getName(), cuctx, path));
        JType tv = (JType) ((HNTypeToken) hnAnnotationCall.getName()).getTypeVal();
        JAnnotationField[] annotationFields = tv.getAnnotationFields();
        HNode[] arr = hnAnnotationCall.getArgs();
        if (arr.length > 0) {
            sb.append("(");
            for (int i = 0; i < arr.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                HNode object = arr[i];
                if (object instanceof HNamedNode) {
                    sb.append(((HNamedNode) object).getName());
                    sb.append("=");
                } else {
                    sb.append(annotationFields[i].getName());
                    sb.append("=");
                }
            }
            sb.append(")");
        }
        return new StringPrec(sb);
    }

    protected String beforedDeclareIDentifier() {
        return "";
    }

    private static class ForEachDec {

        String name;
        String type;
        String value;

        public ForEachDec(String name, String type, String value) {
            this.name = name;
            this.type = type;
            this.value = value;
        }
    }

    private static class JNodeRaw extends HNode {

        private String javaCode;

        public JNodeRaw(String javaCode) {
            super(HNNodeId.H_RAW);
            this.javaCode = javaCode;
        }

        @Override
        public List<JNode> getChildrenNodes() {
            return Collections.emptyList();
        }

        @Override
        protected void findAndReplaceChildren(JNodeFindAndReplace findAndReplace) {
        }
    }

    private static class StringPrec {

        private String str;
        private int prec;

        public StringPrec(String str, int prec) {
            this.str = str;
            this.prec = prec;
        }

        public StringPrec(StringBuilder str) {
            this(str.toString());
        }

        public StringPrec(String str) {
            this.str = str;
            this.prec = Integer.MAX_VALUE;
        }

        @Override
        public String toString() {
            return String.valueOf(str);
        }

        public int length() {
            return str.length();
        }

        public boolean endsWith(String s) {
            return str.endsWith(s);
        }
    }

}
