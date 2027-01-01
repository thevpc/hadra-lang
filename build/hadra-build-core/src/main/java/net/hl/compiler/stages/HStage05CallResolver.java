package net.hl.compiler.stages;

import net.hl.compiler.core.invokables.NegateInvokable;
import net.thevpc.jeep.*;
import net.thevpc.jeep.core.types.DefaultJField;
import net.thevpc.jeep.impl.functions.JSignature;
import net.thevpc.jeep.impl.functions.JMethodInvocationFunction;
import net.thevpc.jeep.impl.types.DefaultJRawMethod;
import net.thevpc.jeep.util.JTypeUtils;
import net.thevpc.jeep.util.JeepUtils;
import net.hl.compiler.core.HFunctionType;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HMissingLinkageException;
import net.hl.compiler.core.elements.*;
import net.hl.compiler.core.invokables.FindMatchFailInfo;
import net.hl.compiler.core.invokables.HLJCompilerContext;
import net.hl.compiler.index.HIndexedField;
import net.hl.compiler.index.HIndexedMethod;
import net.hl.compiler.ast.*;
import net.hl.compiler.utils.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.hl.compiler.HL;
import net.hl.compiler.core.HTask;

public class HStage05CallResolver extends HStageType2 {

    public static final Logger LOG = Logger.getLogger(HStage05CallResolver.class.getName());
    private List<HLJCompilerContext> replays = new ArrayList<>();
    private boolean showFinalErrors = false;
    private boolean inPreprocessor = false;
    private boolean implicitConvertAssignment = true;

    public HStage05CallResolver(boolean inPreprocessor) {
        this.inPreprocessor = inPreprocessor;
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        return options.containsAnyTask(HTask.RESOLVED_AST, HTask.COMPILE, HTask.RUN);
    }

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.RESOLVED_AST};
    }

    public boolean processCompilerStageCurrent(HNode node, HLJCompilerContext compilerContext) {
        switch (node.id()) {
            case H_IDENTIFIER: {
                return onIdentifier((HNIdentifier) node, compilerContext);
            }
            case H_OP_UNARY: {
                return onOpUnaryCall((HNOpUnaryCall) node, compilerContext);
            }
            case H_OP_BINARY: {
                return onOpBinaryCall((HNOpBinaryCall) node, compilerContext);
            }
            case H_DECLARE_IDENTIFIER: {
                return onDeclareIdentifier((HNDeclareIdentifier) node, compilerContext);
            }
            case H_DECLARE_INVOKABLE: {
                return onDeclareInvokable((HNDeclareInvokable) node, compilerContext);
            }
            case H_ARRAY_NEW: {
                return onArrayNew((HNArrayNew) node, compilerContext);
            }
            case H_PARS_POSTFIX: {
                return onParsPostfix((HNParsPostfix) node, compilerContext);
            }
            case H_ASSIGN: {
                return onAssign((HNAssign) node, compilerContext);
            }
            case H_BRACKETS: {
                return onBrackets((HNBrackets) node, compilerContext);
            }
            case H_BRACKETS_POSTFIX: {
                return onBracketsPostfix((HNBracketsPostfix) node, compilerContext);
            }
            case H_OBJECT_NEW: {
                return onObjectNew((HNObjectNew) node, compilerContext);
            }
            case H_ANONYMOUS_NEW: {
                // the value is typed as its parent (`var x = new Runnable() {…}` is a Runnable): the generated class has no name a declaration could use
                HNDeclareType anonDecl = ((HNAnonymousNew) node).getDeclaration();
                if (anonDecl.getjType() == null || anonDecl.getExtends().isEmpty() || HNElementType.get(anonDecl.getExtends().get(0)) == null
                        || HNElementType.get(anonDecl.getExtends().get(0)).getValue() == null) {
                    return false;
                }
                node.setElement(new HNElementExpr(HNElementType.get(anonDecl.getExtends().get(0)).getValue()));
                return true;
            }
            case H_TUPLE: {
                return onTuple((HNTuple) node, compilerContext);
            }
            case H_OP_DOT: {
                return onOpDot((HNOpDot) node, compilerContext);
            }
            case H_OP_COALESCE: {
                return onOpCoalesce((HNOpCoalesce) node, compilerContext);
            }
            case H_DECLARE_TYPE: {
                return onDeclareType((HNDeclareType) node, compilerContext);
            }
            case H_LAMBDA_EXPR: {
                return onLambdaExpression((HNLambdaExpression) node, compilerContext);
            }
            case H_PARS: {
                return onPars((HNPars) node, compilerContext);
            }
            case H_IS: {
                return onIs((HNIs) node, compilerContext);
            }
            case H_IF_WHEN_DO: {
                return onWhenDoBranchNode((HNIf.WhenDoBranchNode) node, compilerContext);
            }
            case H_IF: {
                return onIf((HNIf) node, compilerContext);
            }
            case H_WHILE: {
                return onWhile((HNWhile) node, compilerContext);
            }
            case H_FOR: {
                return onFor((HNFor) node, compilerContext);
            }
            case H_CONTINUE: {
                return onContinue((HNContinue) node, compilerContext);
            }
            case H_BREAK: {
                return onBreak((HNBreak) node, compilerContext);
            }
            case H_DECLARE_TOKEN_IDENTIFIER: {
                return onDeclareTokenIdentifier((HNDeclareTokenIdentifier) node, compilerContext);
            }
            case H_DECLARE_TOKEN_LIST: {
                return onDeclareTokenList((HNDeclareTokenList) node, compilerContext);
            }
            case H_DECLARE_TOKEN_TUPLE: {
                return onDeclareTokenTuple((HNDeclareTokenTuple) node, compilerContext);
            }
            case H_SWITCH: {
                return onSwitch((HNSwitch) node, compilerContext);
            }
            case H_SWITCH_CASE: {
                return onSwitchCase((HNSwitch.SwitchCase) node, compilerContext);
            }
            case H_SWITCH_IS: {
                return onSwitchIs((HNSwitch.SwitchIs) node, compilerContext);
            }
            case H_SWITCH_IF: {
                return onSwitchIf((HNSwitch.SwitchIf) node, compilerContext);
            }
            case H_RETURN: {
                return onReturn((HNReturn) node, compilerContext);
            }
            case H_THROW: {
                return onThrow((HNThrow) node, compilerContext);
            }
            case H_DOT_CLASS: {
                return onDotClass((HNDotClass) node, compilerContext);
            }
            case H_DOT_THIS: {
                return onDotThis((HNDotThis) node, compilerContext);
            }
            case H_EXTENDS: {
                return onExtends((HNExtends) node, compilerContext);
            }
            case H_THIS: {
                return onThis((HNThis) node, compilerContext);
            }
            case H_SUPER: {
                return onSuper((HNSuper) node, compilerContext);
            }
            case H_CATCH: {
                return onCatch((HNTryCatch.CatchBranch) node, compilerContext);
            }
            case H_TRY_CATCH: {
                return onTryCatch((HNTryCatch) node, compilerContext);
            }
            case H_CAST: {
                return onCast((HNCast) node, compilerContext);
            }
            case H_TYPE_TOKEN: {
                return onTypeToken((HNTypeToken) node, compilerContext);
            }
            case H_LITERAL_DEFAULT:
            case H_LITERAL:
            case H_BLOCK:
            case H_STRING_INTEROP:
            case H_IMPORT: {
                //do nothing
                return true;
            }
            case H_META_PACKAGE_GROUP:
            case H_META_PACKAGE_ARTIFACT:
            case H_META_PACKAGE_VERSION:
            case H_META_PACKAGE_ID:
            case H_DECLARE_META_PACKAGE: {
                //wont happen
                throw new JShouldNeverHappenException();
            }

            /////////////////////////////////////////
            case H_META_IMPORT_PACKAGE: {
                return onMetaImportPackage((HNMetaImportPackage) node, compilerContext);

            }

            case X_INVOKABLE_CALL: {
                throw new JShouldNeverHappenException();
            }
        }
        //in stage 1 wont change node instance
        throw new JShouldNeverHappenException("Unsupported node class in " + getClass().getSimpleName() + ": " + node.getClass().getSimpleName());
//        return node;
    }

    private boolean onTypeToken(HNTypeToken node, HLJCompilerContext compilerContext) {
        if (!(node.getTypenameOrVar() instanceof JTypeName)) {
            return true;// a wildcard (`? extends T`) is resolved with the type that carries it
        }
        if (node.getTypeVal() == null) {
            JType r = compilerContext.lookupType(node.getTypename());
            node.setTypeVal(r);
            return r != null;
        }
        return true;
    }

    private boolean onTryCatch(HNTryCatch node, HLJCompilerContext compilerContext) {
        JTypePattern res = null;
        //the resource init is never typed!!
//        if(node.getResource()!=null){
//            JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, node.getResource());
//            if(typePattern==null){
//                return false;
//            }
//            res=JTypeUtils.firstCommonSuperTypePattern(res,typePattern,compilerContext.types());
//        }
        {
            JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, node.getBody());
            if (typePattern == null) {
                return false;
            }
            res = JTypeUtils.firstCommonSuperTypePattern(res, typePattern, compilerContext.types());
        }
        if (node.getResource() != null && node.getResourceHook() == null && ((HNPars) node.getResource()).getItems().length == 1
                && ((HNPars) node.getResource()).getItems()[0] instanceof HNDeclareIdentifier) {
            HNDeclareIdentifier decl = (HNDeclareIdentifier) ((HNPars) node.getResource()).getItems()[0];
            JType rt = decl.getEffectiveIdentifierType() != null ? decl.getEffectiveIdentifierType() : decl.getIdentifierType();
            if (rt == null) {
                return false;
            }
            if (!compilerContext.types().forName("java.lang.AutoCloseable").isAssignableFrom(rt)) {
                // a resource Java cannot close by itself: the user's `using(R r, Consumer<R> body)` runs the body
                JTypePattern bodyLambda = JTypePattern.of(new JType[]{null}, JTypeUtils.forVoid(compilerContext.types()));
                JMethod hook = compilerContext.lookupHookFunction(new String[]{"using", "tryWith"},
                        new JTypePattern[]{JTypePattern.of(rt), bodyLambda}, node.getStartToken(), node);
                if (hook == null) {
                    compilerContext.getLog().jerror("S044", null, node.getStartToken(),
                            "no `try` resource is defined for " + rt.getName() + ": define `fun void using(" + rt.getSimpleName()
                            + " resource, Consumer<" + rt.getSimpleName() + "> body)` (or make it an AutoCloseable)");
                }
                node.setResourceHook(hook);
            }
        }
        List<JType> visitedExceptions = new ArrayList<>();
        for (HNTryCatch.CatchBranch aCatch : node.getCatches()) {
            for (HNTypeToken exceptionType : aCatch.getExceptionTypes()) {
                JType nev = exceptionType.getTypeVal();
                for (JType v : visitedExceptions) {
                    if (v.isAssignableFrom(nev)) {
                        compilerContext.getLog().jerror("X000", "catch", exceptionType.getNameToken(), "expected type already handled by previous " + v.getName());
                    }
                }
                visitedExceptions.add(nev);
            }
            JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, aCatch);
            if (typePattern == null) {
                return false;
            }
            res = JTypeUtils.firstCommonSuperTypePattern(res, typePattern, compilerContext.types());
        }
        //the finally is never typed!!

        HNElementExpr.get(node).setType(res);
        return true;
    }

    private boolean onCatch(HNTryCatch.CatchBranch node, HLJCompilerContext compilerContext) {
        HNDeclareTokenIdentifier id = node.getIdentifier();
        HNTypeToken[] exceptionTypes = node.getExceptionTypes();
        if (exceptionTypes.length == 0) {
            if (id != null) {
                HNElementLocalVar.get(id).setEffectiveType(JTypeUtils.forException(compilerContext.types()));
            }
        } else {
            JType throwableType = JTypeUtils.forThrowable(compilerContext.types());
            JType s = null;
            for (HNTypeToken exceptionType : exceptionTypes) {
                if (throwableType.isAssignableFrom(exceptionType.getTypeVal())) {
                    s = JTypeUtils.firstCommonSuperType(s, exceptionType.getTypeVal(), compilerContext.types());
                } else {
                    compilerContext.getLog().jerror("X000", "catch", exceptionType.getNameToken(), "expected Throwable type");
                }
            }
            if (s == null) {
                s = JTypeUtils.forException(compilerContext.types());
            }
            if (id != null) {
                HNElementLocalVar.get(id).setEffectiveType(s);
            }
        }
        JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, node.getDoNode());
        if (typePattern == null) {
            return false;
        }
        HNElementExpr.get(node).setType(typePattern);
        return true;
    }

    private boolean onExtends(HNExtends node, HLJCompilerContext compilerContext) {
        JType t = compilerContext.lookupType(node.getFullName());
        if (t == null) {
            compilerContext.getLog().jerror("X000", "extends", node.getStartToken(), "type not found : " + node.getFullName());
        }
        node.setElement(new HNElementType(
                t, compilerContext.types()
        ));
        return true;
    }

    private boolean onSuper(HNSuper node, HLJCompilerContext compilerContext) {
        //node.setElement(new HNElementNonExpr());
        return true;
    }

    private boolean onThis(HNThis node, HLJCompilerContext compilerContext) {
        //node.setElement(new HNElementNonExpr());
        return true;
    }

    private boolean onDotClass(HNDotClass node, HLJCompilerContext compilerContext) {
        HNElementExpr e = (HNElementExpr) node.getElement();
        if (e.getType() == null) {
            JType tv = node.getTypeRefName().getTypeVal();
            if (tv != null) {
                e.setType(JTypeUtils.classOf(tv));
            }
        }
        return true;
    }

    private boolean onDotThis(HNDotThis node, HLJCompilerContext compilerContext) {
        HNElementExpr e = (HNElementExpr) node.getElement();
        if (e.getType() == null) {
            JType tv = node.getTypeRefName().getTypeVal();
            if (tv != null) {
                e.setType(tv);
            }
        }

        JType tv = node.getTypeRefName().getTypeVal();
        if (node.isSuperRef()) {
            return tv != null;// `A.super`: any supertype of the class, whose default method is called
        }
        if (tv != null) {
            JType y = compilerContext.lookupEnclosingType(node);
            while (y != null) {
                if (y == tv) {
                    return true;
                }
                y = y.getDeclaringType();
            }
            compilerContext.getLog().jerror("X000", null, node.getStartToken(), "not an enclosing type : " + tv.getName());
        }
        return true;
    }

    private boolean onReturn(HNReturn node, HLJCompilerContext compilerContext) {
        return true;
    }

    private boolean onThrow(HNThrow node, HLJCompilerContext compilerContext) {
        JTypePattern t = compilerContext.getTypePattern(showFinalErrors, node.getExceptionInstance());
        if (t == null) {
            return false;
        }
        if (!node.isYield() && t.isType() && !compilerContext.types().forName("java.lang.Throwable").isAssignableFrom(t.getType())) {
            compilerContext.getLog().jerror("S000", null, node.getStartToken(), "throw requires a Throwable, found " + t.getType().getName());
        }
        return true;
    }

    private boolean onSwitchIf(HNSwitch.SwitchIf node, HLJCompilerContext compilerContext) {
        HNode w = node.getWhenNode();
        HNode d = node.getDoNode();
        JTypePattern wType = compilerContext.getTypePattern(showFinalErrors, w);
        if (wType == null) {
            return false;
        }
        JTypePattern dType = compilerContext.getTypePattern(showFinalErrors, d);
        if (dType == null) {
            return false;
        }

        if (wType.isType() && JTypeUtils.isBooleanResolvableType(wType.getType())) {
            HNElementExpr.get(node).setType(dType);
            return true;
        }
        compilerContext.getLog().jerror("X000", "if statement", w.getStartToken(), "expected boolean condition");
        return true;
    }

    private boolean onSwitchIs(HNSwitch.SwitchIs node, HLJCompilerContext compilerContext) {
        if (node.getIdentifierToken() != null) {
            //when IdentifierToken is present, only one item is present in 'WhenTypes'
            HNElementLocalVar element = (HNElementLocalVar) node.getIdentifierToken().getElement();
            JType typeVal = node.getWhenTypes().get(0).getTypeVal();
            element.setEffectiveType(typeVal);
        }
        List<HNTypeToken> w = node.getWhenTypes();
        for (HNTypeToken hnTypeToken : w) {
            if (hnTypeToken.getTypeVal() == null) {
                return false;
            }
        }
        HNode d = node.getDoNode();
        JTypePattern dType = compilerContext.getTypePattern(showFinalErrors, d);
        if (dType == null) {
            return false;
        }
        HNElementExpr.get(node).setType(dType);
        return true;
    }

    private boolean onSwitchCase(HNSwitch.SwitchCase node, HLJCompilerContext compilerContext) {
        ((HNElementExpr) node.getElement()).setType(JTypeUtils.forVoid(compilerContext.types()));
        return true;
    }

    private boolean onCast(HNCast node, HLJCompilerContext compilerContext) {
        JType tv = ((HNTypeToken) node.getTypeNode()).getTypeVal();
        if (tv == null) {
            return false;
        }
        HNElementExpr.get(node).setType(tv);
        return true;
    }

    /** the type of an arm of a switch expression: `case A: yield v;` (Java's classic form) is the type of its yielded value */
    private JTypePattern switchArmType(HNode arm, HLJCompilerContext compilerContext) {
        HNode last = arm;
        if (last instanceof HNBlock && ((HNBlock) last).getStatements().size() > 0) {
            List<HNode> st = ((HNBlock) last).getStatements();
            last = st.get(st.size() - 1);
        }
        if (last instanceof HNThrow && ((HNThrow) last).isYield()) {
            return compilerContext.getTypePattern(showFinalErrors, ((HNThrow) last).getExceptionInstance());
        }
        return arm.getElement().getTypePattern();
    }

    /** a void arm that neither throws, returns nor leaves the switch (`case A: println(1);`) has no value to give the expression */
    private boolean armHasNoValue(HNode arm, JTypePattern type) {
        if (!type.isType() || !JTypeUtils.isVoid(type.getType())) {
            return false;
        }
        HNode last = arm;
        if (last instanceof HNBlock && ((HNBlock) last).getStatements().size() > 0) {
            List<HNode> st = ((HNBlock) last).getStatements();
            last = st.get(st.size() - 1);
        }
        return !(last instanceof HNThrow || last instanceof HNReturn || last instanceof HNBreak || last instanceof HNContinue);
    }

    private boolean onSwitch(HNSwitch node, HLJCompilerContext compilerContext) {
        if (!node.getUserObjects().containsKey("switchPatternBindingsChecked")) {
            node.getUserObjects().put("switchPatternBindingsChecked", Boolean.TRUE);
            for (HNSwitch.SwitchBranch branch : node.getCases()) {
                if (branch instanceof HNSwitch.SwitchIs) {
                    HNSwitch.SwitchIs is = (HNSwitch.SwitchIs) branch;
                    if (is.getIdentifierToken() != null && is.getWhenTypes().size() > 1) {
                        compilerContext.getLog().jerror("HL-E-SWITCH-PATTERN", "switch", is.getStartToken(),
                                "a type pattern variable cannot bind across alternative types; write separate cases");
                    }
                }
            }
        }
        if (node.isExpressionMode()) {
            JTypePattern t = null;
            for (HNSwitch.SwitchBranch aCase : node.getCases()) {
                HNode e = aCase.getDoNode();
                JTypePattern t2 = armTypePattern(e);
                if (t2 == null) {
                    return false;
                }
                if (armHasNoValue(e, t2)) {
                    compilerContext.getLog().jerror("S000", null, e.getStartToken(),
                            "HL-E-NO-YIELD: an arm of a switch expression must produce a value: write `-> value` or end the arm with `yield value;`");
                    continue;
                }
                t = JTypeUtils.firstCommonSuperTypePattern(t, t2, compilerContext.types());
            }
            if (node.getElseNode() != null) {
                // `default -> e` is a case of the result too
                JTypePattern t2 = armTypePattern(node.getElseNode());
                if (t2 == null) {
                    return false;
                }
                if (armHasNoValue(node.getElseNode(), t2)) {
                    compilerContext.getLog().jerror("S000", null, node.getElseNode().getStartToken(),
                            "HL-E-NO-YIELD: the default arm of a switch expression must produce a value: write `-> value` or end the arm with `yield value;`");
                } else {
                    t = JTypeUtils.firstCommonSuperTypePattern(t, t2, compilerContext.types());
                }
            } else if (!isExhaustiveEnumSwitch(node, compilerContext)) {
                compilerContext.getLog().jerror("S000", null, node.getStartToken(),
                        "HL-E-NO-DEFAULT: a switch expression must have a default arm to produce a value on every path");
            }
            if (t == null) {
                return false;
            }
            HNElementExpr.get(node).setType(t);
        } else {
            if (node.getExpr() != null && node.getCaseHooks() == null) {
                JTypePattern subject = compilerContext.getTypePattern(showFinalErrors, node.getExpr());
                if (subject == null) {
                    return false;
                }
                if (subject.isType() && !isNativeSwitchType(subject.getType(), compilerContext)) {
                    // a subject Java cannot switch on: each `case v:` asks the user's `caseOf(S subject, V value)`
                    List<List<JMethod>> hooks = new ArrayList<>();
                    for (HNSwitch.SwitchBranch branch : node.getCases()) {
                        List<JMethod> forCase = new ArrayList<>();
                        if (branch instanceof HNSwitch.SwitchCase) {
                            for (HNode when : ((HNSwitch.SwitchCase) branch).getWhenNodes()) {
                                JTypePattern wt = compilerContext.getTypePattern(showFinalErrors, when);
                                if (wt == null) {
                                    return false;
                                }
                                JMethod hook = compilerContext.lookupHookFunction(new String[]{"caseOf", "case"},
                                        new JTypePattern[]{subject, wt}, when.getStartToken(), when);
                                forCase.add(hook);
                            }
                        } else {
                            compilerContext.getLog().jerror("X000", null, branch.getStartToken(),
                                    "only `case v:` is available on a subject of type " + subject.getType().getName());
                        }
                        hooks.add(forCase);
                    }
                    boolean any = false;
                    boolean missing = false;
                    for (List<JMethod> h : hooks) {
                        for (JMethod m : h) {
                            any |= m != null;
                            missing |= m == null;
                        }
                    }
                    if (any && missing) {
                        compilerContext.getLog().jerror("S044", null, node.getStartToken(),
                                "a `case` has no `caseOf(" + subject.getType().getSimpleName() + " subject, V value)` for its value's type");
                    }
                    // with no caseOf at all the switch keeps its own meaning (type cases such as `case List:` exist)
                    if (any) {
                        node.setCaseHooks(hooks);
                    }
                }
            }
            HNElementExpr.get(node).setType(JTypeUtils.forVoid(compilerContext.types()));
        }
        return true;
    }

    /**
     * The type an arm of a switch expression gives: the type of its expression, or, for a block that ends with `yield e;` (Java's switch expression),
     * the type of {@code e}. Null while that is not resolved yet.
     */
    private static JTypePattern armTypePattern(HNode arm) {
        if (arm == null || arm.getElement() == null) {
            return null;
        }
        if (arm instanceof HNThrow && ((HNThrow) arm).isYield()) {
            HNode value = ((HNThrow) arm).getExceptionInstance();// `case A: yield e;` is one statement, not a block
            return value == null || value.getElement() == null ? null : value.getElement().getTypePattern();
        }
        if (arm instanceof HNBlock && !((HNBlock) arm).getStatements().isEmpty()) {
            List<HNode> st = ((HNBlock) arm).getStatements();
            HNode last = st.get(st.size() - 1);
            if (last instanceof HNThrow && ((HNThrow) last).isYield()) {
                HNode value = ((HNThrow) last).getExceptionInstance();
                return value == null || value.getElement() == null ? null : value.getElement().getTypePattern();
            }
        }
        return arm.getElement().getTypePattern();
    }

    /** a switch expression over an enum is exhaustive when every constant of the enum has a case label */
    private boolean isExhaustiveEnumSwitch(HNSwitch node, HLJCompilerContext compilerContext) {
        try {
            JTypePattern st = compilerContext.getTypePattern(false, node.getExpr());
            if (st == null || !st.isType()) {
                return false;
            }
            JType subject = st.getType();
            if (subject == null || !compilerContext.types().forName("java.lang.Enum").isAssignableFrom(subject)
                    || isOpenEnumType(subject)) {
                return false;
            }
            java.util.Set<String> constants = new java.util.LinkedHashSet<>();
            for (net.thevpc.jeep.JField f : subject.getDeclaredFields()) {
                if (f.type() != null && subject.getName().equals(f.type().getName())) {
                    constants.add(f.name());
                }
            }
            if (constants.isEmpty()) {
                return false;
            }
            java.util.Set<String> covered = new java.util.LinkedHashSet<>();
            for (HNSwitch.SwitchBranch branch : node.getCases()) {
                if (!(branch instanceof HNSwitch.SwitchCase)) {
                    return false;
                }
                for (HNode when : ((HNSwitch.SwitchCase) branch).getWhenNodes()) {
                    if (!(when.getElement() instanceof HNElementField)) {
                        return false;
                    }
                    net.thevpc.jeep.JField f = ((HNElementField) when.getElement()).getField();
                    if (f == null) {
                        return false;
                    }
                    covered.add(f.name());
                }
            }
            return covered.containsAll(constants);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean isNativeSwitchType(JType t, HLJCompilerContext compilerContext) {
        if (t.isPrimitive()) {
            return true;
        }
        JType unboxed = t.toPrimitive();
        if (unboxed != null && unboxed.isPrimitive()) {
            return true;// Integer, Character...
        }
        String n = t.getName();
        return n.equals("java.lang.String") || n.equals("java.lang.Object")
                || compilerContext.types().forName("java.lang.Enum").isAssignableFrom(t);
    }

    private boolean onDeclareTokenTuple(HNDeclareTokenTuple node, HLJCompilerContext compilerContext) {
        return true;
    }

    private boolean onDeclareTokenList(HNDeclareTokenList node, HLJCompilerContext compilerContext) {
        return true;
    }

    private HNode lookupDeclarationStatement(HNDeclareTokenIdentifier node, HLJCompilerContext compilerContext) {
        HNode n = node.getParentNode();
        while (true) {
            if (n instanceof HNIs) {
                return n;
            } else if (n instanceof HNDeclareIdentifier) {
                return n;
            } else if (n instanceof HNSwitch.SwitchIs) {
                return n;
            } else if (n instanceof HNDeclareTokenList) {
                n = n.getParentNode();
            } else if (n instanceof HNDeclareTokenTuple) {
                n = n.getParentNode();
            } else {
                throw new JShouldNeverHappenException();
            }
        }
    }

    private boolean onDeclareTokenIdentifier(HNDeclareTokenIdentifier node, HLJCompilerContext compilerContext) {
//        HNode p = lookupDeclarationStatement(node, compilerContext);
//        if (p instanceof HNIs) {
//            HNIs n=(HNIs)p;
//            if (n.getIdentifierToken() != null) {
//                HNElementLocalVar element = (HNElementLocalVar) node.getElement();
//                element.setEffectiveType(node.getIdentifierType());
//            }
//        }else if (p instanceof HNSwitch.SwitchIs) {
//            HNSwitch.SwitchIs n=(HNSwitch.SwitchIs)p;
//            if (n.getIdentifierToken() != null) {
//                HNElementLocalVar element = (HNElementLocalVar) node.getElement();
//                element.setEffectiveType(node.getIdentifierType());
//            }
//        }else if (p instanceof HNDeclareIdentifier) {
//            //will be processed later...
////            HNDeclareIdentifier n=(HNDeclareIdentifier)p;
////            if (n.getIdentifierToken() != null) {
////                HNElementLocalVar element = (HNElementLocalVar) node.getElement();
////                element.setEffectiveType(node.getIdentifierType());
////            }
//        }

        return true;
    }

    private boolean onWhile(HNWhile node, HLJCompilerContext compilerContext) {
        HNode expr = node.getExpr();
        JTypePattern exprTypePattern = compilerContext.getTypePattern(showFinalErrors, expr);
        HNode block = node.getBlock();
        JTypePattern blockTypePattern = compilerContext.getTypePattern(showFinalErrors, block);
        if (exprTypePattern == null || blockTypePattern == null) {
            return false;
        }
        if (exprTypePattern.isType() && JTypeUtils.isBooleanResolvableType(exprTypePattern)) {
            ((HNElementExpr) node.getElement()).setType(JTypeUtils.forVoid(compilerContext.types()));
        } else {
            // a condition of another type: the user's `whileDo(Supplier<T> cond, Runnable body)` for that type decides the loop
            JTypePattern condLazy = JTypePattern.of(new JType[0], exprTypePattern.getType());
            JTypePattern bodyLazy = JTypePattern.of(new JType[0], JTypeUtils.forVoid(compilerContext.types()));
            JMethod hook = compilerContext.lookupHookFunction(new String[]{"whileDo", "while"},
                    new JTypePattern[]{condLazy, bodyLazy}, node.getStartToken(), node);
            if (hook == null) {
                compilerContext.getLog().jerror("S044", null, expr.getStartToken(),
                        "no `while` is defined for a condition of type " + exprTypePattern.getType().getName()
                        + ": define `fun void whileDo(Supplier<" + exprTypePattern.getType().getSimpleName() + "> c, Runnable body)`");
            }
            node.setHook(hook);
            ((HNElementExpr) node.getElement()).setType(JTypeUtils.forVoid(compilerContext.types()));
        }
        return true;
    }

    private boolean onFor(HNFor node, HLJCompilerContext compilerContext) {
        JTypePattern bodyToL = node.getBody() == null ? null : compilerContext.getTypePattern(showFinalErrors, node.getBody());
        JTypePattern filterToL = node.getFilter() == null ? null : compilerContext.getTypePattern(showFinalErrors, node.getFilter());
        JTypePattern[] incsToL = compilerContext.getTypePattern(showFinalErrors, node.getIncs());
        JTypePattern[] initToL = compilerContext.getTypePattern(showFinalErrors, node.getInitExprs());

        if (node.getBody() != null && bodyToL == null) {
            return false;
        }
        if (node.getFilter() != null && filterToL == null) {
            return false;
        }
        if (node.getIncs() != null && incsToL == null) {
            return false;
        }
        if (node.getInitExprs() != null && initToL == null) {
            return false;
        }
        List<HNThrow> yields = new ArrayList<>();
        if (node.isExpressionMode() && node.getBody() instanceof HNBlock) {
            collectYields(node.getBody(), yields);
        }
        if (!yields.isEmpty() && node.isIteratorType() && isValuePosition(node)) {
            // `for(x : xs) -> { … yield e; … }` whose value is used: the list of every yielded value
            JTypePattern common = null;
            for (HNThrow y : yields) {
                JTypePattern boxed = yieldElementType(y, compilerContext);
                if (boxed == null) {
                    return false;
                }
                common = common == null ? boxed : JTypeUtils.firstCommonSuperTypePattern(common, boxed, compilerContext.types());
            }
            JType list = compilerContext.types().forName("java.util.List");
            ((HNElementExpr) node.getElement()).setType(list.parametrize(common.getType()));
        } else if (node.isExpressionMode() && bodyToL != null && bodyToL.isType() && !JTypeUtils.isVoid(bodyToL.getType())
                && !(node.getBody() instanceof HNBlock)
                && node.isIteratorType() && isValuePosition(node)) {
            // `for(x : xs) -> e` whose value is used: the list of the values of e (a map)
            JType list = compilerContext.types().forName("java.util.List");
            ((HNElementExpr) node.getElement()).setType(list.parametrize(bodyToL.getType().boxed()));
        } else if (bodyToL == null) {
            ((HNElementExpr) node.getElement()).setType(JTypeUtils.forVoid(compilerContext.types()));
        } else {
            ((HNElementExpr) node.getElement()).setType(bodyToL);
        }
        return true;
    }

    /** the element type a `yield e` or `yield *es` contributes to a for expression */
    private JTypePattern yieldElementType(HNThrow y, HLJCompilerContext compilerContext) {
        JTypePattern yt = compilerContext.getTypePattern(showFinalErrors, y.getExceptionInstance());
        if (yt == null || !yt.isType()) {
            return null;
        }
        if (!y.isSplice()) {
            return JTypePattern.of(yt.getType().boxed());
        }
        ElementTypeAndConstraint cc = HTypeUtils.resolveIterableComponentType(yt.getType(), compilerContext.types());
        if (cc == null || cc.valType == null) {
            compilerContext.getLog().jerror("S000", null, y.getStartToken(),
                    "yield * requires an array or collection, found " + yt.getType().getName());
            return null;
        }
        return JTypePattern.of(cc.valType.boxed());
    }

    /** the `yield`s that belong to this for: those of nested for expressions and of lambdas are theirs */
    private static void collectYields(JNode n, List<HNThrow> out) {
        if (n instanceof HNThrow && ((HNThrow) n).isYield()) {
            out.add((HNThrow) n);
            return;
        }
        if (n instanceof HNLambdaExpression || (n instanceof HNFor && ((HNFor) n).isExpressionMode())) {
            return;
        }
        for (JNode c : n.getChildrenNodes()) {
            if (c != null) {
                collectYields(c, out);
            }
        }
    }

    private static boolean isValuePosition(HNode node) {
        JNode p = node.getParentNode();
        return !(p instanceof HNBlock) && p != null;
    }

    private boolean onContinue(HNContinue node, HLJCompilerContext compilerContext) {
        return true;
    }

    private boolean onBreak(HNBreak node, HLJCompilerContext compilerContext) {
        return true;
    }

    private boolean onIs(HNIs node, HLJCompilerContext compilerContext) {
        if (node.getIdentifierToken() != null) {
            HNElementLocalVar element = (HNElementLocalVar) node.getIdentifierToken().getElement();
            element.setEffectiveType(node.getIdentifierType());
        }
        return true;
    }

    private boolean onWhenDoBranchNode(HNIf.WhenDoBranchNode node, HLJCompilerContext compilerContext) {
        HNode whenNode = (HNode) node.getWhenNode();
        HNode doNode = (HNode) node.getDoNode();
        JTypePattern whenToL = compilerContext.getTypePattern(showFinalErrors, whenNode);
        JTypePattern doToL = compilerContext.getTypePattern(showFinalErrors, doNode);
        if (whenToL == null || doToL == null) {
            return false;
        }
        HNElementExpr ee = (HNElementExpr) node.getElement();
        ee.setType(doToL);
        return true;
    }

    private boolean onIf(HNIf node, HLJCompilerContext compilerContext) {
        boolean stateStd = true;
        List<HNIf.WhenDoBranchNode> std = new ArrayList<>();
        List<HNIf.WhenDoBranchNode> nonStd = new ArrayList<>();
        List<HNode> whenNodeWithLambdas = new ArrayList<>();
        JTypePattern condType = null;
        JTypePattern resultType = null;
        for (HNIf.WhenDoBranchNode branch : node.getBranches()) {
            HNode whenNode = (HNode) branch.getWhenNode();
            HNode doNode = (HNode) branch.getDoNode();
            JTypePattern whenToL = compilerContext.getTypePattern(showFinalErrors, whenNode);
            JTypePattern doToL = compilerContext.getTypePattern(showFinalErrors, doNode);
            if (whenToL == null || doToL == null) {
                return false;
            }
            if (whenToL.isLambda()) {
                whenNodeWithLambdas.add(whenNode);
            }
            if (stateStd) {
                condType = JTypeUtils.firstCommonSuperTypePattern(condType, whenToL, compilerContext.types());
                if (!JTypeUtils.isBooleanResolvableType(whenToL)) {
                    //this is a standard condition
                    stateStd = false;
                    node.setUserObject("WHEN_DO_TYPE", "METHOD");
                    nonStd.add(branch);
                } else {
                    node.setUserObject("WHEN_DO_TYPE", "BOOLEAN");
                    std.add(branch);
                }
            } else {
                condType = JTypeUtils.firstCommonSuperTypePattern(condType, whenToL, compilerContext.types());
                node.setUserObject("WHEN_DO_TYPE", "METHOD");
                nonStd.add(branch);
            }
            resultType = JTypeUtils.firstCommonSuperTypePattern(resultType, doToL, compilerContext.types());
        }
        if (node.getElseNode() != null) {
            JTypePattern elseToL = compilerContext.getTypePattern(showFinalErrors, node.getElseNode());
            if (elseToL == null) {
                return false;
            }
            resultType = JTypeUtils.firstCommonSuperTypePattern(resultType, elseToL, compilerContext.types());
        }
        if (condType == null || condType.isLambda()) {
            compilerContext.getLog().jerror("X000", null, node.getStartToken(), "invalid condition type : " + condType);
            for (HNode whenNodeWithLambda : whenNodeWithLambdas) {
                compilerContext.getLog().jerror("X000", null, whenNodeWithLambda.getStartToken(), "invalid condition type");
            }
        }
        if (resultType == null || resultType.isLambda()) {
            resultType = JTypePattern.of(JTypeUtils.forObject(compilerContext.types()));
        }
        if (condType == null) {
            condType = JTypePattern.of(JTypeUtils.forBoolean(compilerContext.types()));
        }
        // a condition that is not a boolean selects the user's `if` for its type: ifElse(T cond, Supplier<R> then, Supplier<R> else)
        // (Runnable for a statement); an `else if` chain is resolved branch by branch, each by the type of its own condition
        boolean valueForm = !(node.getParentNode() instanceof HNBlock) && !(node.getParentNode() instanceof HNIf)
                && !(node.getParentNode() instanceof HNIf.WhenDoBranchNode);
        List<JMethod> hooks = new ArrayList<>();
        for (HNIf.WhenDoBranchNode branch : node.getBranches()) {
            JTypePattern wt = compilerContext.getTypePattern(showFinalErrors, (HNode) branch.getWhenNode());
            if (wt == null || !wt.isType() || JTypeUtils.isBooleanResolvableType(wt)) {
                hooks.add(null);
                continue;
            }
            JType branchResult = valueForm ? resultType.getType() : JTypeUtils.forVoid(compilerContext.types());
            JTypePattern lazy = JTypePattern.of(new JType[0], branchResult);
            JMethod hook = compilerContext.lookupHookFunction(new String[]{"ifElse", "if"},
                    new JTypePattern[]{wt, lazy, lazy}, branch.getStartToken(), branch);
            if (hook == null) {
                compilerContext.getLog().jerror("S044", null, branch.getWhenNode().getStartToken(),
                        "no `if` is defined for a condition of type " + wt.getType().getName()
                        + ": define `fun R ifElse(" + wt.getType().getSimpleName() + " c, Supplier<R> then, Supplier<R> otherwise)`"
                        + " (or with Runnable for a statement)");
            }
            hooks.add(hook);
        }
        node.setHooks(hooks, valueForm);
        HNElementExpr element = (HNElementExpr) node.getElement();
        element.setType(resultType);
        return true;
    }

    private boolean onPars(HNPars node, HLJCompilerContext compilerContext) {
        if (node.getItems().length == 1) {
            HNode n = node.getItems()[0];
            if (node.getElement() == null) {
                node.setElement(n.getElement());
            }
            if (n.getElement().getTypePattern() != null) {
                if (node.getElement() instanceof HNElementExpr) {
                    HNElementExpr.get(node).setType(n.getElement().getTypePattern());
                } else {
                    node.setElement(new HNElementExpr(n.getElement().getTypePattern()));
                }
                return true;
            }
        }
        return false;
    }

    private boolean onDeclareType(HNDeclareType node, HLJCompilerContext compilerContext) {
        if (!node.getUserObjects().containsKey("valueInheritanceChecked")) {
            node.getUserObjects().put("valueInheritanceChecked", Boolean.TRUE);
            boolean value = HNodeUtils.isModifierAnnotation(node.getAnnotations(), "value");
            for (HNExtends ext : node.getExtends()) {
                JType parent;
                try {
                    parent = compilerContext.lookupType(ext.getFullName());
                } catch (RuntimeException ex) {
                    parent = null;
                }
                if (parent == null) {
                    continue;
                }
                boolean parentValue = parent.getAnnotations().stream().anyMatch(a -> a != null && "value".equals(a.getName()));
                if (value && !parent.isInterface() && !parentValue) {
                    compilerContext.getLog().jerror("HL-E-VALUE", "value", ext.getStartToken(),
                            "@value type `" + node.getName() + "` may extend only another @value type or an interface, not `" + parent.getName() + "`");
                } else if (!value && parentValue) {
                    compilerContext.getLog().jerror("HL-E-VALUE", "value", ext.getStartToken(),
                            "identity type `" + node.getName() + "` cannot extend @value type `" + parent.getName() + "`");
                }
            }
        }
        return true;
    }

    private boolean onMetaImportPackage(HNMetaImportPackage node, HLJCompilerContext compilerContext) {
        return true;
    }

    private boolean onOpCoalesce(HNOpCoalesce node, HLJCompilerContext compilerContext) {
        HNode left = (HNode) node.getLeft();
        HNode right = (HNode) node.getRight();
        if (left.getElement().getTypePattern() == null) {
            return false;
        }
        if (right.getElement().getTypePattern() == null) {
            return false;
        }
        ((HNElementExpr) node.getElement()).setType(
                left.getElement().getType().firstCommonSuperType(
                        right.getElement().getType()
                ));
        return true;
    }

    private boolean onTuple(HNTuple node, HLJCompilerContext compilerContext) {
        JTypePattern[] etypes = compilerContext.getTypePattern(showFinalErrors, node.getItems());
        if (etypes == null) {
            return false;
        }
        boolean err = false;
        for (int i = 0; i < etypes.length; i++) {
            JTypePattern etype = etypes[i];
            if (etype.isLambda()) {
                compilerContext.getLog().jerror("S000", null, node.getItems()[i].getStartToken(), "lambda expressions are not supported in Tuples");
                err = true;
            }
        }
        if (err) {
            return true;
        }
        HNElementExpr e = (HNElementExpr) node.getElement();
        e.setType(HTypeUtils.tupleType(compilerContext.types(), Arrays.stream(etypes).map(JTypePattern::getType).toArray(JType[]::new)));
        return true;
    }

    private static final List<String> NUMERIC_WIDENING = Arrays.asList("byte", "short", "char", "int", "long", "float", "double");

    /** [1.5, 2] is a double array: two different numeric primitives widen to the larger one, anything else goes to the common super type */
    private static JType widerNumeric(JType a, JType b) {
        int ia = a.isPrimitive() ? NUMERIC_WIDENING.indexOf(a.getName()) : -1;
        int ib = b.isPrimitive() ? NUMERIC_WIDENING.indexOf(b.getName()) : -1;
        if (ia >= 0 && ib >= 0) {
            return ia >= ib ? a : b;
        }
        if (a.getName().equals(b.getName())) {
            return a;
        }
        // `[1, "a"]`: a primitive meets a reference, so the box takes part in the search for the common super type
        JType ab = a.boxed();
        JType bb = b.boxed();
        JType common = ab.firstCommonSuperType(bb);
        if (common == null || common.getName().equals("java.lang.Object")) {
            // `[En(), Fr()]`: two classes that only share an interface still have a better element type than Object
            java.util.ArrayDeque<JType> queue = new java.util.ArrayDeque<>(Arrays.asList(ab.getParents()));
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (!queue.isEmpty()) {
                JType x = queue.poll();
                if (!seen.add(x.getName()) || x.getName().equals("java.lang.Object")) {
                    continue;
                }
                if (x.isAssignableFrom(bb)) {
                    return x;
                }
                queue.addAll(Arrays.asList(x.getParents()));
            }
        }
        return common != null ? common : a.getTypes().forName("java.lang.Object");
    }

    private boolean onBrackets(HNBrackets node, HLJCompilerContext compilerContext) {
        if (node.fullChildInfo().equals("HNBracketsPostfix:right")) {
            //will be processed later
        } else {
            //this is an array initialization
            JTypePattern[] allToL = compilerContext.getTypePattern(showFinalErrors, node.getItems());
            if (allToL == null) {
                return false;
            }
            JType arrType = null;
            if (allToL.length == 0) {
                compilerContext.getLog().jerror("S000", null, node.getStartToken(), "could not resolve empty array type");
            } else {
                for (int i = 0; i < allToL.length; i++) {
                    if (allToL[i].isLambda()) {
                        compilerContext.getLog().jerror("S000", null, node.getItems()[i].getStartToken(), "unsupported lambda expressions in array initialization");
                    } else {
                        if (arrType == null) {
                            arrType = allToL[i].getType();
                        } else {
                            arrType = widerNumeric(arrType, allToL[i].getType());
                        }
                    }
                }
                if (arrType != null) {
                    HNElementExpr e = (HNElementExpr) node.getElement();
                    e.setType(arrType.toArray());
                }
            }
        }
        return true;
    }

    private boolean onBracketsPostfix(HNBracketsPostfix node, HLJCompilerContext compilerContext) {
        HNode base = node.getLeft();
        HNode[] inodes = node.getRight().toArray(new HNode[0]);
        JTypePattern baseToL = compilerContext.getTypePattern(showFinalErrors, base);
        JTypePattern[] inodesToL = compilerContext.getTypePattern(showFinalErrors, inodes);
        if (inodesToL == null) {
            return false;
        }
        if (baseToL == null) {
            return false;
        }
        if (onAssign_isLeft(node)) {
            //ignore, will be processed later (in assign node)
        } else {
            boolean acceptMethodImpl = true;
            if (baseToL.getType().isArray()) {
                if (Arrays.stream(inodes)
                        .map(x -> compilerContext.getTypePattern(showFinalErrors, x))
                        .allMatch(x -> x.isType() && x.getType().boxed().getName().equals("java.lang.Integer"))) {
                    // this is a regular array
                    JType arrType = baseToL.getType();
                    if (arrType.arrayDimension() >= inodes.length) {
                        acceptMethodImpl = false;
                        HNElementExpr element = (HNElementExpr) node.getElement();
                        JType tt = arrType;
                        for (int i = 0; i < inodes.length; i++) {
                            if (tt.isArray()) {
                                tt = tt.componentType();
                            } else {
                                compilerContext.getLog().jerror("X000", null, node.getStartToken(), "not an array " + tt);
                            }
                        }
                        element.setType(tt);
                        //ok
                    } else {
                        acceptMethodImpl = false;
                        compilerContext.getLog().jerror("S000", null,
                                inodes[inodes.length - 1].getStartToken(), "array type expected");
                    }
                }
            }
            if (acceptMethodImpl) {
                HNode[] nargs = JeepUtils.arrayAppend(HNode.class, base, inodes);
                JTypePattern[] ntypes = JeepUtils.arrayAppend(JTypePattern.class, baseToL, inodesToL);
                JInvokable m = compilerContext.lookupFunctionMatch(JOnError.TRACE, HExtensionNames.BRACKET_GET_SHORT, HFunctionType.SPECIAL, ntypes, node.getStartToken());
                if (m != null) {
                    HNElementMethod impl = new HNElementMethod(m);
                    impl.setArgNodes(nargs);
                    impl.setArg0TypeProcessed(true);
                    setElement(node, impl);
                    inferType(base, m.getSignature().argType(0), compilerContext);
                    for (int i = 0; i < inodes.length; i++) {
                        inferType(inodes[i], m.getSignature().argType(i + 1), compilerContext);
                    }
                }
            }
        }
        return true;
    }

    private boolean onAssign_isLeft(HNode node) {
        HNode hnode = (HNode) node;
        if (hnode.fullChildInfo().equals("HNAssign:left")) {
            return true;
        }
        if (node.getParentNode() instanceof HNTuple) {
            return onAssign_isLeft(node.getParentNode());
        }
        return false;
    }

    private boolean onObjectNew(HNObjectNew node, HLJCompilerContext compilerContext) {
        JTypePattern[] argTypes = compilerContext.getTypePattern(showFinalErrors, node.getInits());
        if (argTypes == null) {
            return false;
        }
        JType declaringType = node.getObjectTypeName().getTypeVal();
        if (declaringType == null) {
            return false;
        }
        JInvokable m = compilerContext.findConstructorMatch(JOnError.TRACE, declaringType, argTypes, node.getStartToken(), null);
        if (m != null) {
            HNElement e = node.getElement();
            if (e instanceof HNElementConstructor) {
                HNElementConstructor cc = (HNElementConstructor) e;
                cc.setInvokable(m);
                cc.setArgNodes(node.getInits());
            } else {
                setElement(node, new HNElementConstructor(declaringType, m, node.getInits()));
            }
            String dt = declaringType.getRawType() == null ? declaringType.getName() : declaringType.getRawType().getName();
            if (("java.lang.ref.WeakReference".equals(dt) || "java.lang.ref.SoftReference".equals(dt))
                    && argTypes.length >= 1 && argTypes[0].isType() && isValueType(argTypes[0].getType())
                    && !node.getUserObjects().containsKey("valueReferenceChecked")) {
                node.getUserObjects().put("valueReferenceChecked", Boolean.TRUE);
                compilerContext.getLog().jerror("HL-E-NO-IDENTITY", "identity", node.getStartToken(),
                        declaringType.getSimpleName() + " cannot hold @value type `" + argTypes[0].getType().getName() + "`");
            }
        }
        return true;
    }

    protected boolean implicitConvert(JTypePattern leftType, HNode rightNode, HLJCompilerContext compilerContext) {
        JTypePattern rightToL = rightNode.getElement().getTypePattern();
        JToken location = rightNode.getStartToken();

        if (JTypeUtils.isVoid(leftType) && JTypeUtils.isVoid(rightToL)) {
            compilerContext.getLog().jerror("S052", null, location, "void is not an expression");
            return true;
        }

        if (JTypeUtils.isVoid(leftType) || JTypeUtils.isVoid(rightToL)) {
            compilerContext.getLog().jerror("S052", null, location, "void is not an expression");
            return true;
        }

        if (rightToL.isLambda() && leftType.isType()) {
            // a lambda takes its parameter types from the type it is assigned to, the same
            // inference a lambda passed as an argument gets from the parameter type
            inferType(rightNode, leftType.getType(), compilerContext);
            return true;
        }
        if (!leftType.isType() || !rightToL.isType()) {
            return false;
        }
        if (leftType.getType().isAssignableFrom(rightToL.getType())) {
            return true;
        }
        if (implicitConvertAssignment) {
            if (leftType.getType().boxed().isAssignableFrom(rightToL.getType().boxed())) {
                //TODO, check if assign nullable to non nullable
                return true;
            } else {
                JInvokable e = compilerContext.createConverter(JOnError.TRACE, rightToL.getType(), leftType.getType(),
                        rightNode, null);
                if (e != null) {
                    rightNode.getElement().setConverterInvokable(e);
                    return true;
                }
                return true;
            }
        }
        compilerContext.getLog().jerror("S052", null, location, "type mismatch. expected " + leftType + " but found " + rightToL);
        return true;
    }

    private boolean onAssign_deconstruct(HNode left, HNode right, HLJCompilerContext compilerContext) {
        JTypePattern rightToL = compilerContext.getTypePattern(showFinalErrors, right);
        if (rightToL == null) {
            return false;
        }
        switch (left.getElement().getKind()) {
            case LOCAL_VAR:
            case FIELD: {
                JTypePattern leftToL = compilerContext.getTypePattern(showFinalErrors, left);
                if (leftToL == null) {
                    return false;
                }
                if (left.getElement().getKind() == HNElementKind.FIELD) {
                    JField field = ((HNElementField) left.getElement()).getField();
                    if (field.isStatic()) {
                        left.setUserObject("StaticLHS");
                    }
                }
                return implicitConvert(leftToL, right, compilerContext);
            }
            case EXPR: {
                if (left instanceof HNBracketsPostfix) {
                    HNBracketsPostfix aleft = (HNBracketsPostfix) left;
                    HNode base = aleft.getLeft();
                    List<HNode> indicesNodes = aleft.getRight();
                    JTypePattern baseToL = compilerContext.getTypePattern(showFinalErrors, base);
                    JTypePattern[] indicesToL = compilerContext.getTypePattern(showFinalErrors, indicesNodes);
                    if (indicesToL == null) {
                        return false;
                    }
                    if (baseToL == null) {
                        return false;
                    }
                    boolean acceptMethodImpl = true;
                    if (baseToL.getType().isArray()) {
                        if (indicesNodes.stream()
                                .map(x -> compilerContext.getTypePattern(showFinalErrors, x))
                                .allMatch(x -> x.isType() && x.getType().boxed().getName().equals("java.lang.Integer"))) {
                            // this is a regular array
                            JType arrType = baseToL.getType();
                            if (arrType.arrayDimension() >= indicesNodes.size()) {
                                acceptMethodImpl = false;
                                HNElementExpr element = (HNElementExpr) left.getElement();
                                element.setType(
                                        arrType.rootComponentType().toArray(arrType.arrayDimension() - indicesNodes.size())
                                );
                                //ok
                            } else {
                                acceptMethodImpl = false;
                                compilerContext.getLog().jerror("S000", null,
                                        indicesNodes.get(indicesNodes.size() - 1).getStartToken(), "array type expected");
                            }
                        }
                    }
                    if (acceptMethodImpl) {
                        HNode[] nargs = JeepUtils.arrayAppend(HNode.class, base, indicesNodes.toArray(new HNode[0]), right);
                        JTypePattern[] ntypes = JeepUtils.arrayAppend(JTypePattern.class, baseToL, indicesToL, rightToL);
                        JInvokable m = compilerContext.lookupFunctionMatch(JOnError.TRACE, HExtensionNames.BRACKET_SET_SHORT, HFunctionType.SPECIAL, ntypes, left.getStartToken());
                        if (m != null) {
                            HNElementMethod impl = new HNElementMethod(m);
                            impl.setArgNodes(nargs);
                            impl.setArg0TypeProcessed(true);
                            setElement(left, impl);
                            inferType(base, m.getSignature().argType(0), compilerContext);
                            for (int i = 0; i < indicesNodes.size(); i++) {
                                inferType(indicesNodes.get(i), m.getSignature().argType(i + 1), compilerContext);
                            }
                        }
                    } else {
                        if (base.getElement().getKind() == HNElementKind.FIELD) {
                            JField field = ((HNElementField) base.getElement()).getField();
                            if (field.isStatic()) {
                                left.setUserObject("StaticLHS");
                            }
                        }
                    }
                    return true;

                } else if (left instanceof HNTuple) {
                    HNTuple tuple = (HNTuple) left;
                    //de-constructor matcher
                    if (!right.getElement().getTypePattern().isType()) {
                        compilerContext.getLog().jerror("S000", null, right.getStartToken(), "invalid Tuple");
                    } else {
                        JType encountered = right.getElement().getTypePattern().getType();
                        if (!HTypeUtils.isTupleType(encountered)) {
                            compilerContext.getLog().jerror("X000", null, right.getStartToken(), "expected tuple type");
                            return false;
                        }
                        JType[] tupleArgTypes;
                        try {
                            tupleArgTypes = HTypeUtils.tupleArgTypes(encountered);
                        } catch (Exception ex) {
                            compilerContext.getLog().jerror("X000", null, right.getStartToken(), "invalid tuple type");
                            return false;
                        }
                        if (tupleArgTypes.length != tuple.getItems().length) {
                            compilerContext.getLog().jerror("X000", null, right.getStartToken(), "tuple mismatch " + tupleArgTypes.length + "!=" + tuple.getItems().length);
                            return false;
                        }
                        HNElement lelement = tuple.getElement();
                        ((HNElementExpr) lelement).setType(right.getElement().getTypePattern());
                        //if(_checkTypeMismatch(expected,encountered,left.startToken(),compilerContext)){
                        for (int i = 0; i < tupleArgTypes.length; i++) {
                            HNOpDot tempRight = new HNOpDot(
                                    right.copy(),
                                    HTokenUtils.createToken("."),
                                    new HNIdentifier(HTokenUtils.createToken("_" + (i + 1))),
                                    null, null
                            );
                            setElement(tempRight, new HNElementExpr(tupleArgTypes[i]));
                            if (!onAssign_deconstruct(
                                    (HNode) tuple.getItems()[i],
                                    tempRight, compilerContext
                            )) {
                                return false;
                            }
                            if (tuple.getItems()[i].isSetUserObject("StaticLHS")) {
                                left.setUserObject("StaticLHS");
                            }
                        }
                        //}
                    }
                } else {
                    compilerContext.getLog().jerror("X000", null, left.getStartToken(), "invalid assignment");
                }
                break;
            }
        }
        return true;
    }

//    private boolean onAssign0(HNAssign node, HLJCompilerContext compilerContext) {
//        HNode left = (HNode) node.getLeft();
//        HNode right = (HNode) node.getRight();
//        HNElementAssign elementAssign = (HNElementAssign) node.getElement();
//        HNode rightReplace = right;
//        if (right.getElement() != null && HTypeUtils.isTupleType(right.getElement().getTypeOrLambda())) {
//            String vn = compilerContext.nextVarName();
//            HNIdentifier hi = new HNIdentifier(HNodeUtils.createToken(vn));
//            HNElementLocalVar element = new HNElementLocalVar(hi.getName());
//            element.setEffectiveType(right.getElement().getType());
//            hi.setElement(element);
////            elementAssign.setDeclareTempVarName(vn);
//            rightReplace = hi;
//        }
//
//        if (onAssign_deconstruct0(left, rightReplace, compilerContext)) {
//            ((HNElementAssign) node.getElement()).setType(left.getElement().getTypeOrLambda());
//            return true;
//        }
//        return false;
//    }
//    private boolean onAssign_deconstruct0(HNode left, HNode right, HLJCompilerContext compilerContext) {
//        JTypePattern rightToL = compilerContext.jTypeOrLambda(showFinalErrors, right);
//        if (rightToL == null) {
//            return false;
//        }
//        switch (left.getElement().getKind()) {
//            case LOCAL_VAR:
//            case FIELD: {
//                JTypePattern leftToL = compilerContext.jTypeOrLambda(showFinalErrors, left);
//                if (leftToL == null) {
//                    return false;
//                }
//                return implicitConvert(leftToL, right, compilerContext);
//            }
//            case EXPR: {
//                if (left instanceof HNBracketsPostfix) {
//                    HNBracketsPostfix aleft = (HNBracketsPostfix) left;
//                    HNode base = aleft.getLeft();
//                    List<HNode> indicesNodes = aleft.getRight();
//                    JTypePattern baseToL = compilerContext.jTypeOrLambda(showFinalErrors, base);
//                    JTypePattern[] indicesToL = compilerContext.jTypeOrLambdas(showFinalErrors, indicesNodes);
//                    if (indicesToL == null) {
//                        return false;
//                    }
//                    if (baseToL == null) {
//                        return false;
//                    }
//                    boolean acceptMethodImpl = true;
//                    if (baseToL.getType().isArray()) {
//                        if (indicesNodes.stream()
//                                .map(x -> compilerContext.jTypeOrLambda(showFinalErrors, x))
//                                .allMatch(x -> x.isType() && x.getType().boxed().name().equals("java.lang.Integer"))) {
//                            // this is a regular array
//                            JArrayType arrType = (JArrayType) baseToL.getType();
//                            if (arrType.arrayDimension() >= indicesNodes.size()) {
//                                acceptMethodImpl = false;
//                                HNElementExpr element = (HNElementExpr) left.getElement();
//                                element.setType(
//                                        arrType.rootComponentType().toArray(arrType.arrayDimension() - indicesNodes.size())
//                                );
//                                //ok
//                            } else {
//                                acceptMethodImpl = false;
//                                compilerContext.log().error("S000", null, "array type expected",
//                                        indicesNodes.get(indicesNodes.size() - 1).startToken());
//                            }
//                        }
//                    }
//                    if (acceptMethodImpl) {
//                        HNode[] nargs = JeepUtils.arrayAppend(HNode.class, base, indicesNodes.toArray(new HNode[0]), right);
//                        JTypePattern[] ntypes = JeepUtils.arrayAppend(JTypePattern.class, baseToL, indicesToL, rightToL);
//                        JInvokable m = compilerContext.lookupFunctionMatch(JOnError.TRACE, HLExtensionNames.BRACKET_SET_SHORT, HFunctionType.SPECIAL, ntypes, left.startToken());
//                        if (m != null) {
//                            HNElementMethod impl = new HNElementMethod(m);
//                            impl.setArgNodes(nargs);
//                            impl.setArg0TypeProcessed(true);
//                            setElement(left, impl);
//                            inferType(base, m.signature().argType(0), compilerContext);
//                            for (int i = 0; i < indicesNodes.size(); i++) {
//                                inferType(indicesNodes.get(i), m.signature().argType(i + 1), compilerContext);
//                            }
//                        }
//                    }
//                    return true;
//
//                } else if (left instanceof HNTuple) {
//                    HNTuple tuple = (HNTuple) left;
//                    //de-constructor matcher
//                    if (!right.getElement().getTypeOrLambda().isType()) {
//                        compilerContext.log().error("S000", null, "invalid Tuple", right.startToken());
//                    } else {
//                        JType encountered = right.getElement().getTypeOrLambda().getType();
//                        if (!HTypeUtils.isTupleType(encountered)) {
//                            compilerContext.log().error("X000", null, "expected tuple type", right.startToken());
//                            return false;
//                        }
//                        JType[] tupleArgTypes;
//                        try {
//                            tupleArgTypes = HTypeUtils.tupleArgTypes(encountered);
//                        } catch (Exception ex) {
//                            compilerContext.log().error("X000", null, "invalid tuple type", right.startToken());
//                            return false;
//                        }
//                        if (tupleArgTypes.length != tuple.getItems().length) {
//                            compilerContext.log().error("X000", null, "tuple mismatch " + tupleArgTypes.length + "!=" + tuple.getItems().length, right.startToken());
//                            return false;
//                        }
//                        HNElement lelement = tuple.getElement();
//                        ((HNElementExpr) lelement).setType(right.getElement().getTypeOrLambda());
//                        //if(_checkTypeMismatch(expected,encountered,left.startToken(),compilerContext)){
//                        for (int i = 0; i < tupleArgTypes.length; i++) {
//                            HNOpDot tempRight = new HNOpDot(
//                                    right,
//                                    HNodeUtils.createToken("."),
//                                    new HNIdentifier(HNodeUtils.createToken("_" + (i + 1))),
//                                    null, null
//                            );
//                            setElement(tempRight, new HNElementExpr(tupleArgTypes[i]));
//                            if (!onAssign_deconstruct0(
//                                    (HNode) tuple.getItems()[i],
//                                    tempRight, compilerContext
//                            )) {
//                                return false;
//                            }
//                        }
//                        //}
//                    }
//                } else {
//                    throw new JShouldNeverHappenException();
//                }
//                break;
//            }
//        }
//        return true;
//    }
    private boolean onAssign(HNAssign node, HLJCompilerContext compilerContext) {
        HNode left = node.getLeft();
        HNode right = node.getRight();
        if (onAssign_deconstruct(left, right, compilerContext)) {
            ((HNElementAssign) node.getElement()).setType(left.getElement().getTypePattern());
            if (left.isSetUserObject("StaticLHS")) {
                node.setUserObject("StaticAssign");
            }
            return true;
        }
        return false;
    }

    private boolean onDeclareIdentifier(HNDeclareIdentifier node, HLJCompilerContext compilerContext) {
        HNode initValue = node.getInitValue();
        boolean parentIsLambda = node.getParentNode() instanceof HNLambdaExpression;
        if (parentIsLambda) {
            // (Integer x) -> ... declares its type; an untyped one waits for the lambda's target type
            if (node.getIdentifierType() != null) {
                applyDeclareTokenType(node, JTypePattern.of(node.getIdentifierType()), compilerContext);
            }
            return true;
        }
        if (node.getIdentifierType() == null) {
            //inference of identifier type from value
            if (initValue != null) {
                JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, initValue);
                if (typePattern == null) {
                    return false;
                }
                applyDeclareTokenType(node, typePattern, compilerContext);
            } else {
                compilerContext.getLog().jerror("S000", null, node.getStartToken(), "type inference failed with no init value");
            }
        } else {
            JType identifierType = node.getIdentifierType();
            if (node.getAssignOperator() != null && node.getAssignOperator().isImage(":") && initValue != null) {
                // `for (String p : items)`: the declared type is the element's, the initializer is the collection
                for (HNDeclareTokenIdentifier dti : HNodeUtils.flatten(node.getIdentifierToken())) {
                    if (dti.getElement() instanceof HNElementLocalVar) {
                        ((HNElementLocalVar) dti.getElement()).setEffectiveType(identifierType);
                    }
                }
                node.setEffectiveIdentifierType(identifierType);
                return true;
            }
            applyDeclareTokenType(node, JTypePattern.of(identifierType), compilerContext);
        }
        if (initValue != null && node.getIdentifierType() != null) {
            JTypePattern jTypePattern = initValue.getElement().getTypePattern();
            if (jTypePattern == null) {
                //error should be already reported!
                return true;
            }
            widenArrayLiteral(node.getIdentifierType(), initValue);
            return implicitConvert(JTypePattern.of(node.getIdentifierType()), initValue, compilerContext);
        }
        return true;
    }

    /** `long[] q = [1, 2]`: a literal of narrower numeric elements takes the declared (wider) primitive array type */
    private static void widenArrayLiteral(JType declared, HNode init) {
        if (!(init instanceof HNBrackets) || !(init.getElement() instanceof HNElementExpr) || !declared.isArray()) {
            return;
        }
        HNElementExpr e = (HNElementExpr) init.getElement();
        JType lit = e.getType();
        if (lit == null || !lit.isArray() || lit.getName().equals(declared.getName()) || declared.getName().endsWith("[][]") || lit.getName().endsWith("[][]")) {
            return;
        }
        JType dc = declared.rootComponentType();
        JType lc = lit.rootComponentType();
        int id = dc.isPrimitive() ? NUMERIC_WIDENING.indexOf(dc.getName()) : -1;
        int il = lc.isPrimitive() ? NUMERIC_WIDENING.indexOf(lc.getName()) : -1;
        if (id >= 0 && il >= 0 && id > il) {
            e.setType(declared);
        }
    }

    /**
     * A domain that is not iterable can still be looped over when the user defines `forEach(Domain d, Consumer<E> body)` for it:
     * the element type is the Consumer's argument (resolved against the domain's own type arguments when it is a type variable).
     * Records the hook on the enclosing `for`; null when there is none.
     */
    private JType forEachHookElement(HNDeclareIdentifier id, JType domain, HLJCompilerContext compilerContext) {
        JNode p = id.getParentNode();
        if (!(p instanceof HNFor)) {
            return null;
        }
        JTypePattern body = JTypePattern.of(new JType[]{null}, JTypeUtils.forVoid(compilerContext.types()));
        net.thevpc.jeep.JMethod hook = compilerContext.lookupHookFunction(new String[]{"forEach", "for"},
                new JTypePattern[]{JTypePattern.of(domain), body}, id.getStartToken(), id);
        if (hook == null || hook.getArgTypes().length != 2) {
            return null;
        }
        JType[] consumerArgs = hook.getArgTypes()[1].getActualTypeArguments();
        if (consumerArgs.length != 1) {
            return null;
        }
        JType e = consumerArgs[0];
        if (e instanceof JTypeVariable) {
            JType[] declared = hook.getArgTypes()[0].getActualTypeArguments();
            JType[] actual = domain.getActualTypeArguments();
            for (int i = 0; i < declared.length && i < actual.length; i++) {
                if (declared[i].getName().equals(e.getName())) {
                    e = actual[i];
                    break;
                }
            }
            if (e instanceof JTypeVariable) {
                e = JTypeUtils.forObject(compilerContext.types());
            }
        }
        ((HNFor) p).setHook(hook);
        return e;
    }

    /**
     * `var m = names.stream().collect(Collectors.groupingBy(s -> s.length()))`: a variable of a library method (`K`) that no argument ever bound is
     * not a type the declaration can name; it becomes Object, as Java's raw inference would leave it.
     */
    private static JType eraseUnboundLibraryVariables(JType t, HLJCompilerContext compilerContext, int depth) {
        if (t == null || depth > 6 || !t.isParametrizedType()) {
            return t;
        }
        JType result = t;
        for (JType a : t.getActualTypeArguments()) {
            if (a instanceof JTypeVariable && !a.getName().startsWith("?")) {
                Object d = ((JTypeVariable) a).getDeclaration();
                if (d instanceof JMethod && !(((JMethod) d).getDeclaringType() instanceof net.hl.compiler.core.invokables.JTypeFromHIndex)
                        && !(((JMethod) d).getDeclaringType() instanceof net.hl.compiler.core.types.HType)) {
                    result = result.replaceParameter(a.getName(), JTypeUtils.forObject(compilerContext.types()));
                }
            } else if (a != null && a.isParametrizedType()) {
                JType inner = eraseUnboundLibraryVariables(a, compilerContext, depth + 1);
                if (inner != a) {
                    result = result.replaceParameter(a.getName(), inner);
                }
            }
        }
        return result;
    }

    private void applyDeclareTokenType(HNDeclareIdentifier node, JTypePattern identifierType, HLJCompilerContext compilerContext) {
        if ((showFinalErrors || forceFreeVariables) && identifierType != null && identifierType.isType() && identifierType.getType() != null) {
            JType erased = eraseUnboundLibraryVariables(identifierType.getType(), compilerContext, 0);
            if (erased != identifierType.getType()) {
                identifierType = JTypePattern.of(erased);
            }
        }
        applyDeclareTokenType(node.getIdentifierToken(), identifierType, compilerContext);
        if (identifierType.isLambda()) {
            return;// reported above: there is no type to record
        }
        node.setEffectiveIdentifierType(identifierType.getType());
    }

    private void applyDeclareTokenType(HNDeclareToken identifierToken, JTypePattern identifierType, HLJCompilerContext compilerContext) {
        applyDeclareTokenType(identifierToken, identifierType, compilerContext, false);
    }

    private void applyDeclareTokenType(HNDeclareToken identifierToken, JTypePattern identifierType, HLJCompilerContext compilerContext, boolean directValue) {
        if (identifierType.isLambda()) {
            compilerContext.getLog().jerror("S000", null, identifierToken.getStartToken(),
                    "a lambda needs a target type: declare the variable with a functional interface, e.g. `Function<Int,Int> f = x -> x + 1;`");
            return;
        }
        if (identifierToken instanceof HNDeclareTokenIdentifier || identifierToken instanceof HNDeclareTokenList) {
            for (HNDeclareTokenIdentifier dti : HNodeUtils.flatten(identifierToken)) {
                HNElement e = dti.getElement();
                if (e.getKind() == HNElementKind.FIELD) {
                    JField field = ((HNElementField) e).getField();
                    if (field.type() == null) {
                        ((DefaultJField) field).setGenericType(identifierType.getType());
                        //reindex
                        compilerContext.indexer().indexField(new HIndexedField(field, HSharedUtils.getSourceName(identifierToken)));
                    }
                } else if (e.getKind() == HNElementKind.LOCAL_VAR) {
                    HNElementLocalVar lv = (HNElementLocalVar) e;
                    HNDeclareIdentifier id = compilerContext.lookupEnclosingDeclareIdentifier(identifierToken);
                    if (id != null) {
                        if (id.getAssignOperator() == null || id.getAssignOperator().isImage("=") || directValue) {
                            lv.setEffectiveType(identifierType.getType());
                        } else if (id.getAssignOperator().isImage(":")) {
                            ElementTypeAndConstraint cc = HTypeUtils.resolveIterableComponentType(identifierType.getType(), compilerContext.types());
                            JType hooked = cc == null ? forEachHookElement(id, identifierType.getType(), compilerContext) : null;
                            if (hooked != null) {
                                lv.setEffectiveType(hooked);
                            } else if (cc == null) {
                                compilerContext.getLog().jerror("S000", null, identifierToken.getStartToken(), "expected iterable/iterator type");
                            } else {
                                lv.setEffectiveType(cc.valType);
                            }
                        } else {
                            throw new JShouldNeverHappenException();
                        }
                    } else {
                        throw new JShouldNeverHappenException();
                    }
                } else {
                    compilerContext.getLog().jerror("S000", null, identifierToken.getStartToken(), "unexpected value");
                }
            }
        } else if (identifierToken instanceof HNDeclareTokenTuple) {
            HNDeclareTokenTuple tt = (HNDeclareTokenTuple) identifierToken;
            JType tupleType = identifierType.getType();
            boolean fromCollectionOfTuples = false;
            if (!HTypeUtils.isTupleType(tupleType)) {
                HNDeclareIdentifier owner = compilerContext.lookupEnclosingDeclareIdentifier(identifierToken);
                if (owner == null && identifierToken.getParentNode() instanceof HNDeclareIdentifier) {
                    owner = (HNDeclareIdentifier) identifierToken.getParentNode();
                }
                if (owner != null && owner.getAssignOperator() != null && owner.getAssignOperator().isImage(":")) {
                    ElementTypeAndConstraint cc = HTypeUtils.resolveIterableComponentType(tupleType, compilerContext.types());
                    if (cc != null && cc.valType != null) {
                        tupleType = cc.valType;
                        fromCollectionOfTuples = true;
                    }
                }
            }
            if (!HTypeUtils.isTupleType(tupleType)) {
                compilerContext.getLog().jerror("S000", null, identifierToken.getStartToken(), "expected tuple type, found " + tupleType.getName());
            } else {
                JType[] jTypes = HTypeUtils.tupleArgTypes(tupleType);
                if (jTypes.length != tt.getItems().length) {
                    compilerContext.getLog().jerror("S000", null, identifierToken.getStartToken(), "expected tuple elements count mismatch  " + jTypes.length + "!=" + tt.getItems().length);
                } else {
                    for (int i = 0; i < jTypes.length; i++) {
                        applyDeclareTokenType(tt.getItems()[i], JTypePattern.of(jTypes[i]), compilerContext, fromCollectionOfTuples);
                    }
                }
            }
        }
    }

    private boolean onParsPostfix(HNParsPostfix node, HLJCompilerContext compilerContext) {
        //this is a method or field()
        // a.b(c) == HNOpDot(a,HNParsPostfix(b,c))
        //b can be
        //    a function (no a)      : example myFunction(...)
        //    a constructor          : example myPackage.MyTpe(...) or MyTpe(...) or
        //    a method               : example expression.myMethod(...) or this.myMethod(...) or myMethod(...) in non static context
        //    or '(' operator applied on field (when b is a field that supports '(' operator)
        //                           : example myField(...)
        //    or '(' operator applied on expression
        //                           : examples MyMethod(...)(...) or (matrix+matrix)(...)

        HNode left = node.getLeft();
        List<HNode> arguments = node.getRight();
        List<JTypePattern> argTypes = new ArrayList<>();
        for (HNode item : arguments) {
            HNode hitem = item;
            JTypePattern typePattern = compilerContext.getTypePattern(showFinalErrors, hitem);
            if (typePattern == null) {
                return false;
            }
            argTypes.add(typePattern);
        }
        HNode[] argumentsArr = arguments.toArray(new HNode[0]);
        switch (left.id()) {
            case H_IDENTIFIER: {
                HNIdentifier ident = (HNIdentifier) left;
                if (node.getParentNode() instanceof HNOpDot) {
                    HNOpDot d = (HNOpDot) node.getParentNode();
                    if (d.getRight() == node) {
                        return onIdentifierWithPars(ident, node, d.getLeft(), argumentsArr, compilerContext);
                    }
                }
                return onIdentifierWithPars(ident, node, null, argumentsArr, compilerContext);
            }
            case H_OP_DOT: {
                HNOpDot d = (HNOpDot) left;
                if (d.getRight() instanceof HNIdentifier) {
                    HNIdentifier ident = (HNIdentifier) d.getRight();
                    boolean v = onIdentifierWithPars(ident, node, d.getLeft(), argumentsArr, compilerContext);
                    setElement(d, ident.getElement());
                    return v;
                }
                break;
            }
            case H_THIS: {
                HNThis d = (HNThis) left;
                HNode r = compilerContext.lookupEnclosingDeclaration(node, false);
                if (r instanceof HNDeclareInvokable) {
                    HNDeclareInvokable di = (HNDeclareInvokable) r;
                    if (di.isConstr()) {
                        JType tt = compilerContext.getOrCreateType(di.getDeclaringType());
                        JInvokable c = compilerContext.findConstructorMatch(JOnError.TRACE, tt, argTypes.toArray(new JTypePattern[0]), node.getStartToken(), null);
                        if (c != null) {
                            d.setElement(new HNElementConstructor(tt, c, arguments.toArray(new HNode[0])));
                        }
                        HNElementExpr.get(node).setType(JTypeUtils.forVoid(compilerContext.types()));
                        return true;
                    }
                }
                break;
            }
            case H_SUPER: {
                HNSuper d = (HNSuper) left;
                HNode r = compilerContext.lookupEnclosingDeclaration(node, false);
                if (r instanceof HNDeclareInvokable) {
                    HNDeclareInvokable di = (HNDeclareInvokable) r;
                    if (di.isConstr()) {
                        JType tt = compilerContext.getOrCreateType(di.getDeclaringType());
                        JType st = tt.getSuperType();
                        if (st == null) {
                            compilerContext.getLog().jerror("X000", null, node.getStartToken(), "mismatch 'super' call");
                        } else {
                            JInvokable c = compilerContext.findConstructorMatch(JOnError.TRACE, st, argTypes.toArray(new JTypePattern[0]), node.getStartToken(), null);
                            if (c != null) {
                                d.setElement(new HNElementConstructor(st, c, arguments.toArray(new HNode[0])));
                            }
                        }
                        HNElementExpr.get(node).setType(JTypeUtils.forVoid(compilerContext.types()));
                        return true;
                    }
                }
                break;
            }
            case H_TYPE_TOKEN: {
                HNTypeToken d = (HNTypeToken) left;
                JType declaringType = d.getTypeVal();
                if (declaringType == null) {
                    return false;
                }
                JInvokable m = compilerContext.findConstructorMatch(JOnError.TRACE, declaringType, argTypes.toArray(new JTypePattern[0]), node.getStartToken(), null);
                if (m != null) {
                    declaringType = inferConstructedType(declaringType, m, argTypes);
                    HNElement e = node.getElement();
                    if (e instanceof HNElementConstructor) {
                        HNElementConstructor cc = (HNElementConstructor) e;
                        cc.setInvokable(m);
                        cc.setArgNodes(arguments.toArray(new HNode[0]));
                    } else {
                        setElement(node, new HNElementConstructor(declaringType, m, arguments.toArray(new HNode[0])));
                    }
                    String dt = declaringType.getRawType() == null ? declaringType.getName() : declaringType.getRawType().getName();
                    if (("java.lang.ref.WeakReference".equals(dt) || "java.lang.ref.SoftReference".equals(dt))
                            && !argTypes.isEmpty() && argTypes.get(0).isType() && isValueType(argTypes.get(0).getType())
                            && !node.getUserObjects().containsKey("valueReferenceChecked")) {
                        node.getUserObjects().put("valueReferenceChecked", Boolean.TRUE);
                        compilerContext.getLog().jerror("HL-E-NO-IDENTITY", "identity", node.getStartToken(),
                                declaringType.getSimpleName() + " cannot hold @value type `" + argTypes.get(0).getType().getName() + "`");
                    }
                }
                return true;

            }
        }
        JTypePattern t = compilerContext.getTypePattern(node.getLeft());
        if (t == null) {
            return false;
        }
        if (t.isLambda()) {
            compilerContext.getLog().jerror("X000", null, node.getRight().get(0).getStartToken(), "unresolved call of a lambda expression");
            return true;
        }
        argTypes.add(0, t);
        arguments.add(0, node.getLeft());
        JInvokable ctrInvokable = compilerContext.lookupFunctionMatch(JOnError.TRACE, HExtensionNames.FUNCTION_APPLY, HFunctionType.SPECIAL, argTypes.toArray(new JTypePattern[0]), node.getStartToken(), null);
        if (ctrInvokable != null) {
            HNElementMethod element = new HNElementMethod(ctrInvokable);
            element.setArgNodes(arguments.toArray(new HNode[0]));
            element.setArg0TypeProcessed(true);
            setElement(node, element);
        }
        return true;
    }

    private boolean onArrayNew(HNArrayNew node, HLJCompilerContext compilerContext) {
        if (node.getElement() instanceof HNElementExpr) {
            HNElementExpr expr = (HNElementExpr) node.getElement();
            expr.setType(node.getArrayTypeName().getTypeVal());
        }
        if (node.getConstructor() == null) {
            //do nothing this is a standard array creation...
        } else {
            List<JTypePattern> argsTypes = new ArrayList<>();
            List<HNode> argsNodes = new ArrayList<>();
            boolean error = false;
            for (HNode init : node.getInits()) {
                JTypePattern t = compilerContext.getTypePattern(showFinalErrors, init);
                if (t == null) {
                    error = true;
                } else {
                    argsTypes.add(t);
                    argsNodes.add(init);
                }
            }
            JTypePattern t = compilerContext.getTypePattern(showFinalErrors, node.getConstructor());
            if (t == null) {
                error = true;
            } else {
                argsTypes.add(t);
                argsNodes.add(node.getConstructor());
            }
            if (error) {
                return false;
            }
            if (node.getArrayTypeName().getTypeVal() == null) {
                return false;
            }
            String methodName = HSharedUtils.getStaticConstructorName(node.getArrayTypeName().getTypeVal());
            JInvokable f = compilerContext.lookupFunctionMatch(JOnError.TRACE, methodName,
                    HFunctionType.SPECIAL, argsTypes.toArray(new JTypePattern[0]), node.getStartToken());
            if (f != null) {
                HNElementMethod element = new HNElementMethod(f);
                element.setArgNodes(argsNodes.toArray(new HNode[0]));
                element.setArg0TypeProcessed(true);
                setElement(node, element);
                //infer back types
                inferTypes(argsNodes.toArray(new HNode[0]), f.getSignature().argTypes(), compilerContext);
            }
        }
        return true;
    }

    /**
     * x -> ... passed to a call: once the call is resolved, the parameter types of the lambda come
     * from the type of the parameter it is bound to.
     */
    /**
     * first(l) with {@code <T> T first(List<T>)} and {@code l : List<String>} is a String: the method's type variables
     * are bound by matching the declared parameter types against the argument types.
     */
    /** set by {@link #inferGenericReturn}: a variable of the result still waits for the type of a lambda body */
    private boolean inferPending;

    /** a call seen through its generic declaration: the method, its return type, its parameters (aligned with the nodes) and its own variables */
    private static final class GenericView {
        JMethod jm;
        JType ret;
        JType[] params;
        HNode[] nodes;
        JTypeVariable[] vars;
        boolean varArg;
    }

    private GenericView genericView(HNElement ee) {
        if (!(ee instanceof HNElementMethod) || ((HNElementMethod) ee).getInvokable() == null) {
            return null;
        }
        HNElementMethod em = (HNElementMethod) ee;
        if (!(em.getInvokable() instanceof JMethod)) {
            return null;
        }
        JMethod jm = (JMethod) em.getInvokable();
        JTypeVariable[] vars = jm.getTypeParameters();
        JMethod generic = jm;
        boolean converted = false;
        for (int k = 0; k < 4; k++) {
            // the call may go through wrappers (varargs packing, argument conversions such as int -> Integer): the generic
            // declaration is the innermost method
            if (generic instanceof net.thevpc.jeep.impl.functions.JMethodWithVarArg) {
                generic = ((net.thevpc.jeep.impl.functions.JMethodWithVarArg) generic).getMethod();
            } else if (generic instanceof net.thevpc.jeep.impl.functions.ConvertedJMethod2
                    && ((net.thevpc.jeep.impl.functions.ConvertedJMethod2) generic).getOther() instanceof JMethod) {
                generic = (JMethod) ((net.thevpc.jeep.impl.functions.ConvertedJMethod2) generic).getOther();
                converted = true;
            } else {
                break;
            }
        }
        JType ret = generic instanceof DefaultJRawMethod ? ((DefaultJRawMethod) generic).getGenericReturnType() : jm.getReturnType();
        HNode[] nodes = em.getArgNodes();
        JType[] params = !converted
                ? (generic instanceof DefaultJRawMethod && ((DefaultJRawMethod) generic).getGenericSignature() != null
                        && ((DefaultJRawMethod) generic).getGenericSignature().argTypes().length == jm.getSignature().argTypes().length
                        ? ((DefaultJRawMethod) generic).getGenericSignature().argTypes() : jm.getSignature().argTypes())
                : generic instanceof DefaultJRawMethod && ((DefaultJRawMethod) generic).getGenericSignature() != null
                ? ((DefaultJRawMethod) generic).getGenericSignature().argTypes()
                : generic.getSignature().argTypes();
        if (converted && nodes != null && !generic.isStatic() && nodes.length == params.length + 1) {
            // the nodes of an instance call start with the receiver, the declared parameters do not
            JType[] withReceiver = new JType[params.length + 1];
            System.arraycopy(params, 0, withReceiver, 1, params.length);
            params = withReceiver;
        }
        if (vars.length == 0 && ret != null) {
            // a reflective method does not list its own <T>: they are the type variables its signature mentions
            // (`static <T> List<T> asList(T... a)`, `<R,A> R collect(Collector<? super T,A,R> c)`), minus the declaring class's own
            java.util.Set<JTypeVariable> found = new java.util.LinkedHashSet<>();
            collectTypeVariables(ret, found, 0);
            for (JType p : params) {
                collectTypeVariables(p, found, 0);
            }
            java.util.Set<String> ofClass = new java.util.HashSet<>();
            if (!generic.isStatic() && generic.getDeclaringType() != null) {
                for (JTypeVariable v : generic.getDeclaringType().getTypeParameters()) {
                    ofClass.add(v.getName());
                }
            }
            found.removeIf(v -> v.getName().startsWith("?") || ofClass.contains(v.getName()));
            vars = found.toArray(new JTypeVariable[0]);
        }
        GenericView g = new GenericView();
        g.jm = jm;
        g.ret = ret;
        g.params = params;
        g.nodes = nodes;
        g.vars = vars;
        g.varArg = ((converted ? generic : jm).getSignature().isVarArgs()
                || (generic instanceof DefaultJRawMethod && ((DefaultJRawMethod) generic).getHostMethod() != null
                && ((DefaultJRawMethod) generic).getHostMethod().isVarArgs())) && params.length > 0 && params[params.length - 1].isArray();
        return g;
    }

    /**
     * `stream.max(Comparator.comparingInt(j -> j.cost))`: the argument is a generic call whose lambda cannot know its parameter
     * (`T`) by itself. The parameter the argument is passed to (`Comparator<? super Job>`) says what the argument's result must be
     * (`Comparator<T>`), hence `T = Job`; the lambdas of the argument are then typed with that.
     */
    private void propagateExpectedTypes(HNElement outer, HLJCompilerContext compilerContext) {
        propagateExpectedTypes(outer, compilerContext, null, 0);
    }

    /** {@code inherited}: what the call this one is an argument of already pinned down (`groupingBy(…, mapping(w -> …))`: T = String reaches `mapping`) */
    private void propagateExpectedTypes(HNElement outer, HLJCompilerContext compilerContext, Map<String, JType> inherited, int level) {
        GenericView og = genericView(outer);
        if (og == null || og.nodes == null || og.nodes.length != og.params.length || level > 4) {
            return;
        }
        // the outer call's own variables, from its other arguments (`Collections.sort(jobs, …)`: T = Job)
        Map<String, JType> outerBound = new LinkedHashMap<>();
        if (inherited != null) {
            outerBound.putAll(inherited);
        }
        for (int j = 0; j < og.nodes.length; j++) {
            JTypePattern at = compilerContext.getTypePattern(false, og.nodes[j]);
            if (at != null && at.isType() && og.params[j] != null) {
                bindTypeVariables(og.params[j], at.getType(), og.vars, outerBound, 0);
            }
        }
        // the declaring class's own variables, from the receiver (`Stream<String>.collect(Collector<? super T,A,R>)`: T = String)
        Map<String, JType> receiverBound = new LinkedHashMap<>();
        if (outer instanceof HNElementMethod && ((HNElementMethod) outer).arg0Type != null && ((HNElementMethod) outer).arg0Type.isType()
                && og.jm.getDeclaringType() != null) {
            JType decl = og.jm.getDeclaringType();
            JType recv = ((HNElementMethod) outer).arg0Type.getType();
            JType match = HTypeUtils.findParameterized(recv, decl.getRawType() == null ? decl.getName() : decl.getRawType().getName(), 0);
            JType rawDecl = decl.getRawType() == null ? decl : decl.getRawType();
            if (match != null && match.isParametrizedType()) {
                JTypeVariable[] tps = rawDecl.getTypeParameters();
                JType[] acts = match.getActualTypeArguments();
                for (int k = 0; k < tps.length && k < acts.length; k++) {
                    if (!(acts[k] instanceof JTypeVariable)) {
                        receiverBound.put(tps[k].getName(), acts[k]);
                    }
                }
            }
        }
        for (int i = 0; i < og.nodes.length; i++) {
            HNode arg = og.nodes[i];
            if (!(arg.getElement() instanceof HNElementMethod) || og.params[i] == null) {
                continue;
            }
            JType expected = og.params[i];
            for (Map.Entry<String, JType> b : outerBound.entrySet()) {
                expected = expected.replaceParameter(b.getKey(), b.getValue());
            }
            for (Map.Entry<String, JType> b : receiverBound.entrySet()) {
                expected = expected.replaceParameter(b.getKey(), b.getValue());
            }
            HNElementMethod inner = (HNElementMethod) arg.getElement();
            GenericView ig = genericView(inner);
            if (ig == null || ig.ret == null || ig.nodes == null || ig.nodes.length != ig.params.length) {
                continue;
            }
            boolean hasLambda = false;
            boolean hasCall = false;
            for (HNode n : ig.nodes) {
                hasLambda |= n instanceof HNLambdaExpression;
                hasCall |= n.getElement() instanceof HNElementMethod;
            }
            if (!hasLambda && !hasCall) {
                continue;
            }
            Map<String, JType> free = new LinkedHashMap<>();
            unifyExpected(ig.ret, expected, free, 0);
            if (free.isEmpty()) {
                continue;
            }
            for (int k = 0; k < ig.nodes.length; k++) {
                if (!(ig.nodes[k] instanceof HNLambdaExpression) || ig.params[k] == null) {
                    continue;
                }
                JType p = ig.params[k];
                for (Map.Entry<String, JType> b : free.entrySet()) {
                    p = p.replaceParameter(b.getKey(), b.getValue());
                }
                inferType(ig.nodes[k], p, compilerContext);
            }
            JType result = ig.ret;
            for (Map.Entry<String, JType> b : free.entrySet()) {
                result = result.replaceParameter(b.getKey(), b.getValue());
            }
            if (result != ig.ret) {
                inner.setInferredReturnType(result);
            }
            inner.expectedBindings = free;
            // the arguments of this argument may be calls with lambdas of their own: they inherit what was just pinned down
            propagateExpectedTypes(inner, compilerContext, free, level + 1);
        }
    }

    /** binds the free variables of {@code produced} (`Comparator<T>`) from the type {@code expected} (`Comparator<? super Job>`) at the same positions */
    /**
     * `TreeMap(m)` with `m : Map<String, List<Int>>` builds a `TreeMap<String, List<Int>>`: the class's own type variables are bound by matching the
     * constructor's declared parameters against the arguments (what Java's `new TreeMap<>(m)` does). The raw type stays when a variable is left unbound.
     */
    private static JType inferConstructedType(JType declaring, JInvokable ctor, List<JTypePattern> argTypes) {
        if (declaring == null || !declaring.isRawType() || declaring.getTypeParameters().length == 0 || argTypes.isEmpty()) {
            return declaring;
        }
        try {
            JType[] params = ctor.getSignature().argTypes();
            if (ctor instanceof net.thevpc.jeep.JRawConstructor && ((net.thevpc.jeep.JRawConstructor) ctor).getGenericSignature() != null
                    && ((net.thevpc.jeep.JRawConstructor) ctor).getGenericSignature().argTypes().length == params.length) {
                // the erased signature of `Box(T v)` is `Box(Object)`: the variable is only in the generic one
                params = ((net.thevpc.jeep.JRawConstructor) ctor).getGenericSignature().argTypes();
            }
            JTypeVariable[] vars = declaring.getTypeParameters();
            Map<String, JType> bound = new LinkedHashMap<>();
            for (int i = 0; i < params.length && i < argTypes.size(); i++) {
                JTypePattern at = argTypes.get(i);
                if (at != null && at.isType() && params[i] != null) {
                    bindTypeVariables(params[i], at.getType(), vars, bound, 0);
                }
            }
            JType[] actual = new JType[vars.length];
            for (int i = 0; i < vars.length; i++) {
                actual[i] = bound.get(vars[i].getName());
                if (actual[i] == null) {
                    return declaring;
                }
                if (actual[i].isPrimitive()) {
                    actual[i] = actual[i].boxed();// Box(21) is a Box<Integer>
                }
            }
            return declaring.parametrize(actual);
        } catch (RuntimeException any) {
            return declaring;
        }
    }

    private static void unifyExpected(JType produced, JType expected, Map<String, JType> free, int depth) {
        if (produced == null || expected == null || depth > 8) {
            return;
        }
        if (produced instanceof JTypeVariable && !produced.getName().startsWith("?")) {
            JType e = expected;
            if (e instanceof JTypeVariable && e.getName().startsWith("?")) {
                JTypeVariable w = (JTypeVariable) e;
                JType[] b = w.lowerBounds() != null && w.lowerBounds().length > 0 ? w.lowerBounds() : w.upperBounds();
                e = b != null && b.length > 0 ? b[0] : null;
            }
            if (e != null && !(e instanceof JTypeVariable) && !free.containsKey(produced.getName())) {
                free.put(produced.getName(), e);
            }
            return;
        }
        if (produced.isParametrizedType() && expected.isParametrizedType()
                && produced.getRawType() != null && produced.getRawType().getName().equals(expected.getRawType().getName())) {
            JType[] pa = produced.getActualTypeArguments();
            JType[] ea = expected.getActualTypeArguments();
            for (int i = 0; i < pa.length && i < ea.length; i++) {
                unifyExpected(pa[i], ea[i], free, depth + 1);
            }
        }
    }

    private void inferGenericReturn(HNElement ee, HLJCompilerContext compilerContext) {
        inferPending = false;
        if (ee instanceof HNElementConstructor) {
            // `ArrayList(list)`, `TreeMap(m)`: the class's variables come from the constructor's arguments
            HNElementConstructor cc = (HNElementConstructor) ee;
            if (cc.getInvokable() != null && cc.getArgNodes() != null && cc.getDeclaringType() != null && cc.getDeclaringType().isRawType()
                    && cc.getDeclaringType().getTypeParameters().length > 0) {
                List<JTypePattern> argTypes = new ArrayList<>();
                for (HNode an : cc.getArgNodes()) {
                    argTypes.add(compilerContext.getTypePattern(false, an));
                }
                JType inferred = inferConstructedType(cc.getDeclaringType(), cc.getInvokable(), argTypes);
                if (inferred != cc.getDeclaringType()) {
                    cc.setDeclaringType(inferred);
                }
            }
            return;
        }
        GenericView g = genericView(ee);
        if (g == null) {
            return;
        }
        HNElementMethod em = (HNElementMethod) ee;
        JMethod jm = g.jm;
        JTypeVariable[] vars = g.vars;
        JType ret = g.ret;
        HNode[] nodes = g.nodes;
        JType[] params = g.params;
        boolean varArg = g.varArg;
        if (vars.length == 0 || ret == null || nodes == null
                || (nodes.length != params.length && !(varArg && nodes.length >= params.length - 1))) {
            return;
        }
        Map<String, JType> bound = new LinkedHashMap<>();
        Map<String, JType> freeOfArguments = new LinkedHashMap<>();
        {
            // `items.filter(e -> e.id == v)` with `<T> filter(Collection<T>, Predicate<T>)`: the other arguments pin T down, and the lambda's
            // parameter is typed from that before its body is looked at
            Map<String, JType> pre = new LinkedHashMap<>();
            boolean anyLambda = false;
            for (int i = 0; i < nodes.length && i < params.length; i++) {
                JTypePattern at = compilerContext.getTypePattern(false, nodes[i]);
                if (at != null && at.isLambda()) {
                    anyLambda = true;
                } else if (at != null && at.isType() && params[i] != null && !(varArg && i >= params.length - 1)) {
                    bindTypeVariables(params[i], at.getType(), vars, pre, 0);
                }
            }
            if (anyLambda && !pre.isEmpty()) {
                for (int i = 0; i < nodes.length && i < params.length; i++) {
                    JTypePattern at = compilerContext.getTypePattern(false, nodes[i]);
                    if (at != null && at.isLambda() && params[i] != null) {
                        JType p = params[i];
                        for (Map.Entry<String, JType> b : pre.entrySet()) {
                            p = p.replaceParameter(b.getKey(), b.getValue());
                        }
                        inferType(nodes[i], p, compilerContext);
                    }
                }
            }
        }
        for (int i = 0; i < nodes.length; i++) {
            JTypePattern at = compilerContext.getTypePattern(false, nodes[i]);
            if (at != null && at.isLambda() && i < params.length && params[i] != null) {
                // `twice.andThen(x -> x + 1)`: the variable in the functional interface's result position is what the lambda returns
                JType lambdaResult = at.getLambdaReturnType();
                if (lambdaResult == null && nodes[i] instanceof HNLambdaExpression && ((HNLambdaExpression) nodes[i]).isImmediateBody()) {
                    JTypePattern bt = compilerContext.getTypePattern(false, ((HNLambdaExpression) nodes[i]).getBody());
                    if (bt != null && bt.isType()) {
                        lambdaResult = bt.getType();
                    }
                }
                JType fr = functionalResultArgument(params[i]);
                if (fr != null) {
                    if (lambdaResult != null) {
                        bindTypeVariables(fr, lambdaResult, vars, bound, 0);
                    } else {
                        inferPending = true;// the lambda's body is not typed yet: look again later
                    }
                }
                continue;
            }
            if (at != null && at.isType()) {
                JType p;
                if (varArg && i >= params.length - 1) {
                    // `Arrays.asList("a","b")`: each trailing argument is an element of the T... parameter (a single array argument is the array itself)
                    boolean asArray = nodes.length == params.length && at.getType().isArray();
                    p = asArray ? params[params.length - 1] : params[params.length - 1].componentType();
                } else {
                    p = params[i];
                }
                bindTypeVariables(p, at.getType(), vars, bound, 0);
                // the argument may itself be a generic call with variables of its own (`Collectors.toList()`: Collector<T,?,List<T>>)
                // that this parameter pins down (`Collector<? super Job,A,R>`: T = Job)
                if (nodes[i].getElement() instanceof HNElementMethod) {
                    unifyExpected(at.getType(), p, freeOfArguments, 0);
                    // `collect(groupingBy(s -> s.length()))`: while the argument's own result still has a variable only its lambda can bind (K),
                    // this call waits for it instead of settling on Object
                    HNElementMethod argCall = (HNElementMethod) nodes[i].getElement();
                    boolean argHasLambda = false;
                    if (argCall.getArgNodes() != null) {
                        for (HNode an : argCall.getArgNodes()) {
                            argHasLambda |= an instanceof HNLambdaExpression;
                        }
                    }
                    if (argHasLambda && hasFreeVariable(at.getType(), argCall.expectedBindings, 0)) {
                        inferPending = true;
                    }
                }
            }
        }
        if (bound.isEmpty()) {
            return;
        }
        if (em.expectedBindings != null) {
            // what the enclosing call pinned down is part of this result too, whatever the lambdas add to it
            for (Map.Entry<String, JType> eb : em.expectedBindings.entrySet()) {
                if (!bound.containsKey(eb.getKey())) {
                    freeOfArguments.putIfAbsent(eb.getKey(), eb.getValue());
                }
            }
        }
        if (!freeOfArguments.isEmpty()) {
            for (Map.Entry<String, JType> b : bound.entrySet()) {
                JType v = b.getValue();
                for (Map.Entry<String, JType> fr : freeOfArguments.entrySet()) {
                    if (v != null && fr.getValue() != null) {
                        v = v.replaceParameter(fr.getKey(), fr.getValue());
                    }
                }
                b.setValue(v);
            }
        }
        JType result = ret;
        for (Map.Entry<String, JType> b : bound.entrySet()) {
            if (b.getValue() != null) {// a variable that never got a type stays a variable
                result = result.replaceParameter(b.getKey(), b.getValue());
            }
        }
        if (em.expectedBindings != null) {
            for (Map.Entry<String, JType> eb : em.expectedBindings.entrySet()) {
                result = result.replaceParameter(eb.getKey(), eb.getValue());
            }
        }
        if (result != ret) {
            em.setInferredReturnType(result);
        }
    }

    /** `Function<? super T,? extends V>` -> `? extends V`: the type argument standing in the result position of the functional method */
    private static JType functionalResultArgument(JType fi) {
        if (fi == null || !fi.isParametrizedType() || fi.getRawType() == null) {
            return null;
        }
        JMethod abstractMethod = null;
        for (JMethod m : fi.getRawType().getDeclaredMethods()) {
            if (m.isAbstract() && !m.isStatic()) {
                if (abstractMethod != null) {
                    return null;
                }
                abstractMethod = m;
            }
        }
        JType declaredResult = abstractMethod == null ? null
                : abstractMethod instanceof DefaultJRawMethod ? ((DefaultJRawMethod) abstractMethod).getGenericReturnType()
                : abstractMethod.getReturnType();
        if (declaredResult == null || !(declaredResult instanceof JTypeVariable)) {
            return null;
        }
        String rv = declaredResult.getName();
        JTypeVariable[] tps = fi.getRawType().getTypeParameters();
        JType[] args = fi.getActualTypeArguments();
        for (int i = 0; i < tps.length && i < args.length; i++) {
            if (tps[i].getName().equals(rv)) {
                return args[i];
            }
        }
        return null;
    }

    /** true when {@code t} still mentions a type variable (not a wildcard) that {@code pinned} does not name */
    private static boolean hasFreeVariable(JType t, Map<String, JType> pinned, int depth) {
        if (t == null || depth > 6) {
            return false;
        }
        if (t instanceof JTypeVariable) {
            return !t.getName().startsWith("?") && (pinned == null || !pinned.containsKey(t.getName()));
        }
        if (t.isArray()) {
            return hasFreeVariable(t.componentType(), pinned, depth + 1);
        }
        for (JType a : t.getActualTypeArguments()) {
            if (hasFreeVariable(a, pinned, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    private static void collectTypeVariables(JType t, java.util.Set<JTypeVariable> out, int depth) {
        if (t == null || depth > 6) {
            return;
        }
        if (t instanceof JTypeVariable) {
            out.add((JTypeVariable) t);
            return;
        }
        if (t.isArray()) {
            collectTypeVariables(t.componentType(), out, depth + 1);
            return;
        }
        for (JType a : t.getActualTypeArguments()) {
            collectTypeVariables(a, out, depth + 1);
        }
    }

    /** the closest supertype two types share: a common superclass other than Object, else a shared interface, else Object */
    private static JType commonSuperType(JType a, JType b) {
        for (JType c = a.getSuperType(); c != null && !c.getName().equals("java.lang.Object"); c = c.getSuperType()) {
            if (c.isAssignableFrom(b)) {
                return c;
            }
        }
        java.util.ArrayDeque<JType> queue = new java.util.ArrayDeque<>();
        for (JType c = a; c != null; c = c.getSuperType()) {
            queue.addAll(java.util.Arrays.asList(c.getInterfaces()));
        }
        while (!queue.isEmpty()) {
            JType i = queue.poll();
            if (i.isAssignableFrom(b)) {
                return i;
            }
            queue.addAll(java.util.Arrays.asList(i.getInterfaces()));
        }
        for (JType c = a; c != null; c = c.getSuperType()) {
            if (c.getName().equals("java.lang.Object")) {
                return c;
            }
        }
        return a;
    }

    private static void bindTypeVariables(JType param, JType arg, JTypeVariable[] vars, Map<String, JType> bound, int depth) {
        if (param == null || arg == null || depth > 8) {
            return;
        }
        if (param instanceof JTypeVariable) {
            JTypeVariable pv = (JTypeVariable) param;
            if (pv.getName().startsWith("?")) {
                // ? extends T / ? super T: the variable is in the bound
                JType[] b = pv.lowerBounds() != null && pv.lowerBounds().length > 0 ? pv.lowerBounds() : pv.upperBounds();
                if (b != null && b.length > 0) {
                    bindTypeVariables(b[0], arg, vars, bound, depth + 1);
                }
                return;
            }
            for (JTypeVariable v : vars) {
                if (v.getName().equals(pv.getName())) {
                    if (!bound.containsKey(v.getName()) && !(arg instanceof JTypeVariable)) {
                        bound.put(v.getName(), arg.isPrimitive() ? arg.boxed() : arg);
                    } else if (bound.containsKey(v.getName()) && !(arg instanceof JTypeVariable)) {
                        // `List.of(Circle(), Rect())`: the variable is the types' closest common supertype, not the first one met
                        JType had = bound.get(v.getName());
                        JType now = arg.isPrimitive() ? arg.boxed() : arg;
                        if (!had.isAssignableFrom(now)) {
                            bound.put(v.getName(), now.isAssignableFrom(had) ? now : commonSuperType(had, now));
                        }
                    }
                    return;
                }
            }
            return;
        }
        if (param.isArray() && arg.isArray()) {
            bindTypeVariables(param.componentType(), arg.componentType(), vars, bound, depth + 1);
            return;
        }
        if (param.isParametrizedType()) {
            JType rawName = param.getRawType();
            JType match = HTypeUtils.findParameterized(arg, rawName.getName(), 0);
            if (match != null && match.isParametrizedType()) {
                JType[] pa = param.getActualTypeArguments();
                JType[] aa = match.getActualTypeArguments();
                for (int i = 0; i < pa.length && i < aa.length; i++) {
                    bindTypeVariables(pa[i], aa[i], vars, bound, depth + 1);
                }
            }
        }
    }

    private void inferLambdaArguments(HNElement ee, HLJCompilerContext compilerContext) {
        HNode[] nodes = null;
        JType[] types = null;
        if (ee instanceof HNElementMethod) {
            HNElementMethod m = (HNElementMethod) ee;
            if (m.getInvokable() != null) {
                nodes = m.getArgNodes();
                types = m.getInvokable().getSignature().argTypes();
            }
        } else if (ee instanceof HNElementConstructor) {
            HNElementConstructor c = (HNElementConstructor) ee;
            if (c.getInvokable() != null) {
                nodes = c.getArgNodes();
                types = c.getInvokable().getSignature().argTypes();
            }
        }
        if (nodes == null || types == null || nodes.length != types.length) {
            return;
        }
        inferTypes(nodes, types, compilerContext);
    }

    protected void inferTypes(HNode[] nodes, JType[] types, HLJCompilerContext compilerContext) {
        for (int i = 0; i < nodes.length; i++) {
            HNode node = nodes[i];
            JTypePattern t = compilerContext.getTypePattern(false, node);
            if (t.isLambda()) {
                inferType(node, types[i], compilerContext);
            }
        }
    }

    /**
     * A lambda parameter cannot be a wildcard: for {@code Consumer<? super Integer>} the parameter
     * is an Integer, for {@code Function<? extends Number,...>} a Number, for a bare {@code ?} an Object.
     */
    private static JType wildcardBound(JType t, HLJCompilerContext compilerContext) {
        if (t instanceof net.thevpc.jeep.JTypeVariable && t.getName().startsWith("?")) {
            net.thevpc.jeep.JTypeVariable w = (net.thevpc.jeep.JTypeVariable) t;
            JType[] lower = w.lowerBounds();
            if (lower != null && lower.length > 0 && lower[0] != null) {
                return lower[0];
            }
            JType[] upper = w.upperBounds();
            if (upper != null && upper.length > 0 && upper[0] != null) {
                return upper[0];
            }
            return JTypeUtils.forObject(compilerContext.types());
        }
        return t;
    }

    private boolean forceFreeVariables;

    protected void inferType(HNode node, JType type, HLJCompilerContext compilerContext) {
        JTypePattern t = compilerContext.getTypePattern(false, node);
        if (t.isLambda()) {
            HNode hnode = (HNode) node;
            HNElementLambda e = (HNElementLambda) hnode.getElement();
            e.setInferredType(type);
            List<HNDeclareIdentifier> arguments = ((HNLambdaExpression) node).getArguments();
            JSignature atypes = JTypeUtils.extractLambdaArgTypesOrError(type, arguments.size(), hnode.getStartToken(), compilerContext.getLog());
            if (atypes != null) {
                for (int i = 0; i < arguments.size(); i++) {
                    //TODO may be call : atypes.acceptAndExpand()
                    if (arguments.get(i).getIdentifierTypeNode() != null) {
                        continue;// `(Job j) -> …`: the declared type is the parameter's type, not the interface's variable
                    }
                    JType paramType = wildcardBound(atypes.argType(i), compilerContext);
                    if (paramType instanceof net.thevpc.jeep.JTypeVariable && !forceFreeVariables && !showFinalErrors) {
                        // `Comparator.comparingInt(j -> j.cost)`: T is not known yet, the call this one is an argument of tells it
                        // (see propagateExpectedTypes); at the end the variable's bound is used
                        continue;
                    }
                    Object declaredBinderType = hnode.getUserObjects().get("quantifierBinderDeclaredType");
                    if (declaredBinderType instanceof HNTypeToken && !hnode.getUserObjects().containsKey("quantifierBinderTypeChecked")
                            && !(paramType instanceof net.thevpc.jeep.JTypeVariable)) {
                        hnode.getUserObjects().put("quantifierBinderTypeChecked", Boolean.TRUE);
                        HNTypeToken dt = (HNTypeToken) declaredBinderType;
                        JType declaredType = null;
                        try {
                            declaredType = dt.getTypeVal() != null ? dt.getTypeVal() : compilerContext.lookupType(dt.getTypename());
                        } catch (RuntimeException ignored) {
                        }
                        if (declaredType != null) {
                            boolean compatible;
                            try {
                                compatible = JTypeUtils.getAssignationCost(declaredType.boxed(), JTypePattern.of(paramType.boxed())) >= 0;
                            } catch (RuntimeException ex) {
                                compatible = declaredType.boxed().isAssignableFrom(paramType.boxed())
                                        || paramType.boxed().isAssignableFrom(declaredType.boxed());
                            }
                            if (!compatible) {
                                compilerContext.getLog().jerror("HL-E-QUANTIFIER-BINDER-TYPE",
                                        "quantifier", hnode.getStartToken(),
                                        "quantifier binder `" + arguments.get(i).getIdentifierName() + "` is declared as " + declaredType
                                                + " but its domain yields " + paramType);
                            }
                        }
                    }
                    applyDeclareTokenType(arguments.get(i), JTypePattern.of(paramType), compilerContext);
                }
            }
            if (((HNLambdaExpression) node).isImmediateBody() && ((HNLambdaExpression) node).getBody() instanceof HNLambdaExpression) {
                // curried: the lambda it returns is typed by the result of the functional interface (`Function<Int,Function<Int,Int>>`: `Function<Int,Int>`)
                JType result = functionalResultArgument(type);
                if (result != null) {
                    inferType(((HNLambdaExpression) node).getBody(), wildcardBound(result, compilerContext), compilerContext);
                }
            }
        }
    }

    private boolean onDeclareInvokable(HNDeclareInvokable node, HLJCompilerContext compilerContext) {
        if (node.getReturnType() == null) {
            //inference of method type from body
            HNode initValue = node.getBody();
            if (initValue == null) {
                //no body
                compilerContext.getLog().jerror("S000", null, node.getStartToken(), "type inference failed for function/method without body");
            } else {
                if (node.getInvokable() instanceof DefaultJRawMethod) {
                    DefaultJRawMethod method = (DefaultJRawMethod) node.getInvokable();
                    if (method.getGenericReturnType() == null) {
                        JType ert = null;
                        if (method.getSignature().toString().equals("main(java.lang.String[])")) {
                            ert = JTypeUtils.forVoid(compilerContext.types());
                            method.setGenericReturnType(ert);
                            compilerContext.indexer().indexMethod(new HIndexedMethod(method, HSharedUtils.getSourceName(node)));
                        } else {
                            HNode[] exitPoints = initValue.getExitPoints();
                            if (exitPoints.length == 0) {
                                compilerContext.getLog().jerror("S000", null, initValue.getStartToken(), "type inference failed for function/method without body");
                            } else {
                                JTypePattern[] args = compilerContext.getTypePattern(showFinalErrors, exitPoints);
                                if (args == null) {
                                    return false;
                                }
                                boolean error = false;
                                for (int i = 0; i < args.length; i++) {
                                    if (args[i].isLambda()) {
                                        error = true;
                                        compilerContext.getLog().jerror("S000", null, initValue.getStartToken(), "type inference failed with unresolvable lambda expression");
                                        break;
                                    } else {
                                        ert = ert == null ? args[i].getType() : ert.firstCommonSuperType(args[i].getType());
                                    }
                                }
                                if (!error && ert != null) {
                                    //ert = method.genericReturnType();
                                    method.setGenericReturnType(ert);
                                    compilerContext.indexer().indexMethod(new HIndexedMethod(method, HSharedUtils.getSourceName(node)));
                                }
                            }
                        }
                        ert = method.getGenericReturnType();
                        node.setEffectiveReturnType(ert);
                    }
                }
            }
//            compilerContext.log().error("S000", "type inference failed with unresolvable function/method result", node.startToken());
        }
        checkFinalOverride(node, compilerContext);
        checkOverrideAnnotation(node, compilerContext);
        return true;
    }

    private JType declaringTypeOfMethod(HNDeclareInvokable node, JMethod method, HLJCompilerContext compilerContext) {
        JType owner = method.getDeclaringType();
        if (owner == null) {
            HNDeclareType tn = compilerContext.lookupEnclosingDeclareTypeImmediate(node);
            if (tn != null) {
                owner = compilerContext.getOrCreateType(tn);
            }
        }
        return owner;
    }

    private static JMethod findInheritedMethod(JType owner, JMethod method) {
        java.util.Set<String> visited = new java.util.HashSet<>();
        java.util.ArrayDeque<JType> queue = new java.util.ArrayDeque<>();
        for (JType p : owner.getParents()) {
            if (p != null) {
                queue.add(p);
            }
        }
        if (owner.getSuperType() != null) {
            queue.add(owner.getSuperType());
        }
        for (JType i : owner.getInterfaces()) {
            if (i != null) {
                queue.add(i);
            }
        }
        while (!queue.isEmpty()) {
            JType parent = queue.removeFirst();
            if (parent == null || parent == owner) {
                continue;
            }
            String key = parent.getName();
            if (!visited.add(key)) {
                continue;
            }
            for (JMethod candidate : parent.getDeclaredMethods()) {
                if (sameOverrideSignature(method, candidate)) {
                    return candidate;
                }
            }
            for (JType p : parent.getParents()) {
                if (p != null) {
                    queue.addLast(p);
                }
            }
            for (JType i : parent.getInterfaces()) {
                if (i != null) {
                    queue.addLast(i);
                }
            }
        }
        return null;
    }

    private static boolean isFinalMethod(JMethod method) {
        for (net.thevpc.jeep.JAnnotationInstance annotation : method.getAnnotations()) {
            if ("final".equals(annotation.getName())) {
                return true;
            }
        }
        for (net.thevpc.jeep.JModifier modifier : method.getModifiers()) {
            if ("final".equals(modifier.name())) {
                return true;
            }
        }
        return false;
    }

    /** `@final` on an inherited method forbids overriding it, with or without an `@override` marker on the child */
    private void checkFinalOverride(HNDeclareInvokable node, HLJCompilerContext compilerContext) {
        if (node.isConstructor()) {
            return;
        }
        JInvokable invokable = node.getInvokable();
        if (!(invokable instanceof JMethod)) {
            return;
        }
        JMethod method = (JMethod) invokable;
        JType owner = declaringTypeOfMethod(node, method, compilerContext);
        if (owner == null) {
            return;
        }
        JMethod inherited = findInheritedMethod(owner, method);
        if (inherited != null && isFinalMethod(inherited)) {
            compilerContext.getLog().jerror("HL-E-FINAL-OVERRIDE", "override", node.getStartToken(),
                    "`" + method.getName() + "` is @final in a supertype and cannot be overridden");
        }
    }

    /**
     * `@override` is normative in the dialect (SPEC/decisions): it must name a method inherited from a superclass or interface.
     * The dialect front end keeps the marker and the generator skips it as a language marker; the check is done here while the
     * declaring type and its parents are resolved.
     */
    private void checkOverrideAnnotation(HNDeclareInvokable node, HLJCompilerContext compilerContext) {
        if (!hasOverrideAnnotation(node)) {
            return;
        }
        if (node.isConstructor()) {
            compilerContext.getLog().jerror("HL-E-NOT-OVERRIDE", "override", node.getStartToken(),
                    "@override is not allowed on a constructor");
            return;
        }
        JInvokable invokable = node.getInvokable();
        if (!(invokable instanceof JMethod)) {
            return;
        }
        JMethod method = (JMethod) invokable;
        JType owner = declaringTypeOfMethod(node, method, compilerContext);
        if (owner == null) {
            return;
        }
        if (findInheritedMethod(owner, method) != null) {
            return;
        }
        compilerContext.getLog().jerror("HL-E-NOT-OVERRIDE", "override", node.getStartToken(),
                "`" + method.getName() + "` is marked @override but no supertype declares a method with the same signature");
    }

    /** `@override` (the dialect marker) and Java's `@Override` are the same annotation (DECISIONS 10.4) */
    private static boolean hasOverrideAnnotation(HNDeclareInvokable node) {
        if (HNAnnotationList.isModifier("override", node.getAnnotations())) {
            return true;
        }
        for (HNAnnotationCall call : node.getAnnotations()) {
            if (call.getName() instanceof HNTypeToken) {
                String n = ((HNTypeToken) call.getName()).getTypenameOrVar().name();
                if ("Override".equals(n) || "java.lang.Override".equals(n)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean sameOverrideSignature(JMethod a, JMethod b) {
        if (!a.getName().equals(b.getName())) {
            return false;
        }
        JType[] aa = a.getArgTypes();
        JType[] ba = b.getArgTypes();
        if (aa.length != ba.length) {
            return false;
        }
        for (int i = 0; i < aa.length; i++) {
            if (!sameOverrideType(aa[i], ba[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameOverrideType(JType a, JType b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a == b || a.equals(b)) {
            return true;
        }
        if (a.isArray() && b.isArray()) {
            return sameOverrideType(a.componentType(), b.componentType());
        }
        if (a.isArray() != b.isArray()) {
            return false;
        }
        if (a.isVar() || b.isVar()) {
            return a.isVar() && b.isVar();
        }
        JType ar = a.getRawType();
        JType br = b.getRawType();
        if (ar != null && br != null) {
            return ar.getName().equals(br.getName());
        }
        return a.getName().equals(b.getName());
    }

    private boolean onOpBinaryCall(HNOpBinaryCall node, HLJCompilerContext compilerContext) {
        String opName = node.getNameToken().image;
        HNode left = node.getLeft();
        HNode right = node.getRight();
        JTypePattern[] args = compilerContext.getTypePattern(showFinalErrors, left, right);
        if (args == null) {
            return false;
        }
        boolean negated = false;
        if (opName.equals("!in")) {
            opName = "in";
            negated = true;
        }
//        if (args != null) {
        JInvokable f = compilerContext.lookupFunctionMatch(JOnError.TRACE, opName, HFunctionType.SPECIAL, args, node.getStartToken());
        if (f != null) {
            if (negated) {
                f = new NegateInvokable(f, f.getSignature(), compilerContext.getContext());
            }
            HNElementMethod element = new HNElementMethod(f);
            element.setArgNodes(new HNode[]{node.getLeft(), node.getRight()});
            element.setArg0Kind(HNElementMethod.Arg0Kind.NONE);
            element.setArg0TypeProcessed(true);
            setElement(node, element);
            inferType(left, f.getSignature().argType(0), compilerContext);
            inferType(right, f.getSignature().argType(1), compilerContext);
        }
//        } else if (
//                node.getType() == null &&
//                        HSharedUtils.isComparisonOperator(opName)
//                        &&
//                        (HSharedUtils.isNullLiteral(left))
//                        || (HSharedUtils.isNullLiteral(right))
//        ) {
//            node.setType(compilerContext.types().forName("boolean"));
//        }
        return true;
    }

    private boolean onOpUnaryCall(HNOpUnaryCall node, HLJCompilerContext compilerContext) {
        String opName = node.getNameToken().image;
        HNode expr = node.getExpr();
        JTypePattern args = compilerContext.getTypePattern(showFinalErrors, expr);
        if (args == null) {
            return false;
        }
        switch (opName) {
            case "++":
            case "--": {
                if (args.isType()) {
                    switch (args.getType().getName()) {
                        case "byte":
                        case "short":
                        case "char":
                        case "int":
                        case "long":
                        case "float":
                        case "double":
                        case "java.lang.Byte":
                        case "java.lang.Short":
                        case "java.lang.Character":
                        case "java.lang.Integer":
                        case "java.lang.Long":
                        case "java.lang.Float":
                        case "java.lang.Double": {
                            //this is a standard operator that cannot (for now)
                            //be treated as a method
                            HNElementExpr ee = (HNElementExpr) node.getElement();
                            ee.setType(args.getType());
                            return true;
                        }
                    }
                }
            }
        }
        JInvokable f = compilerContext.lookupFunctionMatch(JOnError.TRACE, opName,
                node.isPrefixOperator() ? HFunctionType.PREFIX_UNARY : HFunctionType.POSTFIX_UNARY, new JTypePattern[]{args}, node.getStartToken());
        if (f != null) {
            HNElementMethod element = new HNElementMethod(f);
            element.setArgNodes(new HNode[]{expr});
            element.setArg0TypeProcessed(true);
            setElement(node, element);
            inferType(expr, f.getSignature().argType(0), compilerContext);
        }
        return true;
    }

    protected boolean onIdentifierWithPars(HNIdentifier childNodeIdent, HNParsPostfix parentNodeParsPostfix, HNode dotBase, HNode[] arguments, HLJCompilerContext compilerContext) {
        boolean lhs = false;
        if (arguments != null) {
            JTypePattern[] argTypes = compilerContext.getTypePattern(showFinalErrors, arguments);
            if (argTypes == null) {
                return false;
            }
        }
        if (dotBase != null) {
            JTypePattern a = compilerContext.getTypePattern(showFinalErrors, dotBase);
            if (a == null) {
                return false;
            }
        }
        HNElement ee = compilerContext.lookupElement(JOnError.TRACE, childNodeIdent.getName(), dotBase, arguments, lhs, childNodeIdent.getStartToken(),
                childNodeIdent.getParentNode(), null);
        if (ee != null) {
            HNElement previous = parentNodeParsPostfix.getElement();
            if (previous instanceof HNElementMethod && ee instanceof HNElementMethod && ((HNElementMethod) previous).expectedBindings != null
                    && ((HNElementMethod) ee).expectedBindings == null) {
                // a lookup builds a fresh element each pass: what the enclosing call pinned down must survive it
                ((HNElementMethod) ee).expectedBindings = ((HNElementMethod) previous).expectedBindings;
            }
            setElement(childNodeIdent, ee);
            setElement(parentNodeParsPostfix, childNodeIdent.getElement());
            if (parentNodeParsPostfix.getParentNode() instanceof HNOpDot && ((HNOpDot) parentNodeParsPostfix.getParentNode()).getRight() == parentNodeParsPostfix) {
                // `Collectors.groupingBy(…)`: the dot shares the call's element, and is not looked at again
                ((HNode) parentNodeParsPostfix.getParentNode()).setElement(ee);
            }
            inferLambdaArguments(ee, compilerContext);
            propagateExpectedTypes(ee, compilerContext);
            inferGenericReturn(ee, compilerContext);
            checkValueIdentityUse(parentNodeParsPostfix, dotBase, arguments, ee, compilerContext);
            checkValueReferenceConstruction(parentNodeParsPostfix, ee, arguments, compilerContext);
            if (ee.getTypePattern() == null) {
                return false;
            }
            if (inferPending && !showFinalErrors) {
                // dependants must not see the half-inferred type (`Function<Integer,V>`): untyped until the lambda body is.
                // Except the call this one is an argument of: it is that call that tells the lambda its parameter type
                HNode top = parentNodeParsPostfix;
                if (top.getParentNode() instanceof HNOpDot && ((HNOpDot) top.getParentNode()).getRight() == top) {
                    top = (HNode) top.getParentNode();
                }
                boolean asArgument = top.getParentNode() instanceof HNParsPostfix
                        && ((HNParsPostfix) top.getParentNode()).getLeft() != top;
                if (!asArgument) {
                    parentNodeParsPostfix.setElement(new HNElementExpr());
                }
                return false;
            }
            return true;
        }
        return false;
    }

    private static boolean isOpenEnumType(JType t) {
        if (t == null) {
            return false;
        }
        JType raw = t.getRawType() == null ? t : t.getRawType();
        for (JAnnotationInstance a : raw.getAnnotations()) {
            if (a != null && "open".equals(a.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isValueType(JType t) {
        return isValueType(t, 0);
    }

    private static boolean isValueType(JType t, int depth) {
        if (t == null || depth > 4) {
            return false;
        }
        if (t instanceof net.thevpc.jeep.JTypeVariable) {
            net.thevpc.jeep.JTypeVariable v = (net.thevpc.jeep.JTypeVariable) t;
            if (v.upperBounds() != null) {
                for (JType ub : v.upperBounds()) {
                    if (ub != null && !"java.lang.Object".equals(ub.getName()) && isValueType(ub, depth + 1)) {
                        return true;
                    }
                }
            }
            return false;
        }
        JType raw = t.getRawType() == null ? t : t.getRawType();
        for (JAnnotationInstance a : raw.getAnnotations()) {
            if (a != null && "value".equals(a.getName())) {
                return true;
            }
        }
        for (JAnnotationInstance a : t.getAnnotations()) {
            if (a != null && "value".equals(a.getName())) {
                return true;
            }
        }
        return false;
    }

    private void checkValueReferenceConstruction(HNode callNode, HNElement ee, HNode[] arguments, HLJCompilerContext compilerContext) {
        if (!(ee instanceof HNElementConstructor) || arguments == null || arguments.length < 1
                || callNode.getUserObjects().containsKey("valueReferenceChecked")) {
            return;
        }
        JType dt = ((HNElementConstructor) ee).getDeclaringType();
        if (dt == null) {
            return;
        }
        String dn = dt.getRawType() == null ? dt.getName() : dt.getRawType().getName();
        if (!"java.lang.ref.WeakReference".equals(dn) && !"java.lang.ref.SoftReference".equals(dn)) {
            return;
        }
        JTypePattern at = compilerContext.getTypePattern(false, arguments[0]);
        if (at != null && at.isType() && isValueType(at.getType())) {
            callNode.getUserObjects().put("valueReferenceChecked", Boolean.TRUE);
            compilerContext.getLog().jerror("HL-E-NO-IDENTITY", "identity", callNode.getStartToken(),
                    dt.getSimpleName() + " cannot hold @value type `" + at.getType().getName() + "`");
        }
    }

    /** `@value` types have no identity: `System.identityHashCode`, `wait` and `notify` are rejected with `HL-E-NO-IDENTITY` */
    private void checkValueIdentityUse(HNParsPostfix call, HNode dotBase, HNode[] arguments, HNElement ee, HLJCompilerContext compilerContext) {
        if (!(ee instanceof HNElementMethod) || call.getUserObjects().containsKey("identityUseChecked")) {
            return;
        }
        JInvokable inv = ((HNElementMethod) ee).getInvokable();
        if (!(inv instanceof JMethod)) {
            return;
        }
        JMethod m = (JMethod) inv;
        String name = m.getName();
        if ("ordinal".equals(name) && dotBase != null && !call.getUserObjects().containsKey("openEnumOrdinalChecked")) {
            JTypePattern r = compilerContext.getTypePattern(false, dotBase);
            if (r != null && r.isType() && isOpenEnumType(r.getType())) {
                call.getUserObjects().put("openEnumOrdinalChecked", Boolean.TRUE);
                compilerContext.getLog().jerror("HL-E-OPEN-ENUM", "open enum", call.getStartToken(),
                        "ordinal() is not available on an open enum; compare or persist constants by name");
            }
        }
        if ("identityHashCode".equals(name) && m.getDeclaringType() != null
                && "java.lang.System".equals(m.getDeclaringType().getName())) {
            if (arguments != null && arguments.length >= 1) {
                JTypePattern a = compilerContext.getTypePattern(false, arguments[0]);
                if (a != null && a.isType() && isValueType(a.getType())) {
                    call.getUserObjects().put("identityUseChecked", Boolean.TRUE);
                    compilerContext.getLog().jerror("HL-E-NO-IDENTITY", "identity", call.getStartToken(),
                            "System.identityHashCode cannot be used on @value type `" + a.getType().getName() + "`");
                }
            }
            return;
        }
        if (dotBase != null && ("wait".equals(name) || "notify".equals(name) || "notifyAll".equals(name))) {
            JTypePattern r = compilerContext.getTypePattern(false, dotBase);
            if (r != null && r.isType() && isValueType(r.getType())) {
                call.getUserObjects().put("identityUseChecked", Boolean.TRUE);
                compilerContext.getLog().jerror("HL-E-NO-IDENTITY", "identity", call.getStartToken(),
                        "`" + name + "` cannot be used on @value type `" + r.getType().getName() + "`");
            }
        }
    }

    protected boolean onIdentifierWithoutPars(HNIdentifier node, HNode dotBase, HLJCompilerContext compilerContext) {
        if(node.getParentNode() instanceof HNMetaImportPackage){
            return true;
        }
        boolean lhs = false;
        if (dotBase == null && node.getParentNode() instanceof HNSwitch.SwitchCase
                && node.getParentNode().getParentNode() instanceof HNSwitch) {
            // `case LOW:` of a switch on an enum: the constant of the subject's own type
            HNode subject = ((HNSwitch) node.getParentNode().getParentNode()).getExpr();
            JTypePattern st = subject == null ? null : compilerContext.getTypePattern(showFinalErrors, subject);
            if (st == null) {
                return false;
            }
            if (st.isType()) {
                JField constant = null;
                try {
                    constant = st.getType().getDeclaredField(node.getName());
                } catch (JEvalException notThere) {
                    constant = null;
                }
                if (constant != null && compilerContext.types().forName("java.lang.Enum").isAssignableFrom(st.getType())) {
                    setElement(node, new HNElementField(constant));
                    return true;
                }
            }
        }
        if (dotBase != null) {
            HNElementKind kind = dotBase.getElement().getKind();
            if (kind != HNElementKind.PACKAGE && kind != HNElementKind.TYPE) {
                if (compilerContext.getTypePattern(showFinalErrors, dotBase) == null) {
                    return false;
                }
            }
        }
        HNElement e = compilerContext.lookupElement(JOnError.TRACE, node.getName(), dotBase, null, lhs, node.getStartToken(),
                node.getParentNode(), null);
        if (e != null) {
            setElement(node, e);
            if ((e.getKind() == HNElementKind.FIELD || e.getKind() == HNElementKind.LOCAL_VAR) && e.getTypePattern() == null) {
                // a variable whose type is still being inferred (`var h=m(3)` before `fun m` is typed): look again later
                return false;
            }
        }
        return e != null;
    }

    /** the `return` statements of a lambda body, not those of lambdas nested in it */
    private static void collectReturns(JNode n, List<HNReturn> out) {
        if (n instanceof HNReturn) {
            out.add((HNReturn) n);
            return;
        }
        if (n instanceof HNLambdaExpression) {
            return;
        }
        for (JNode c : n.getChildrenNodes()) {
            if (c != null) {
                collectReturns(c, out);
            }
        }
    }

    private boolean onLambdaExpression(HNLambdaExpression node, HLJCompilerContext compilerContext) {
        if (showFinalErrors && node.getElement() instanceof HNElementLambda
                && ((HNElementLambda) node.getElement()).getInferredType() != null) {
            // nothing told the lambda its parameter types (the variable stayed free): they are the variable's bounds
            boolean missing = false;
            for (HNDeclareIdentifier a : node.getArguments()) {
                missing |= a.getEffectiveIdentifierType() == null && a.getIdentifierType() == null;
            }
            if (missing) {
                forceFreeVariables = true;
                try {
                    inferType(node, ((HNElementLambda) node.getElement()).getInferredType(), compilerContext);
                } finally {
                    forceFreeVariables = false;
                }
            }
        }
        List<HNDeclareIdentifier> arguments = node.getArguments();
        boolean ok = true;
        List<JType> argTypes = new ArrayList<>();
        for (HNDeclareIdentifier argument : arguments) {
            JType eit = argument.getEffectiveIdentifierType();
            if (eit == null) {
                eit = argument.getIdentifierType();
            }
            if (eit == null) {
                ok = false;
//                return false;
            }
            argTypes.add(eit);
        }
        HNode b = node.getBody();
        JTypePattern t = compilerContext.getTypePattern(false, b);
        if (b instanceof HNBlock && !node.isSetUserObject("constructBody")) {
            // a block lambda returns what its `return`s return (none: void), so `() -> { …; return n; }` is a Callable, not a Runnable
            List<HNReturn> returns = new ArrayList<>();
            collectReturns(b, returns);
            JTypePattern common = null;
            boolean unknown = false;
            for (HNReturn r : returns) {
                if (r.getExpr() == null) {
                    continue;
                }
                JTypePattern rt = compilerContext.getTypePattern(false, r.getExpr());
                if (rt == null || !rt.isType()) {
                    unknown = true;
                } else {
                    common = common == null ? rt : JTypeUtils.firstCommonSuperTypePattern(common, rt, compilerContext.types());
                }
            }
            if (!unknown && common != null) {
                t = common;
            } else if (!unknown && !returns.isEmpty() || (!unknown && returns.isEmpty() && t != null && false)) {
                t = JTypePattern.of(JTypeUtils.forVoid(compilerContext.types()));
            }
        }
        if (t == null) {
            ok = false;
//            return false;
        }
        HNElementLambda element = (HNElementLambda) node.getElement();
        // `a -> b -> a + b`: a body that is itself a lambda has no type of its own, the target's result type gives it one (see inferType)
        element.setArgTypes(argTypes.toArray(new JType[0]), t == null || t.isLambda() ? null : t.getType());
        if (!node.getUserObjects().containsKey("lambdaYieldChecked")) {
            node.getUserObjects().put("lambdaYieldChecked", Boolean.TRUE);
            HNode body = node.getBody();
            if (body != null && !(body instanceof HNLambdaExpression)) {
                checkYieldsCrossLambda(body, compilerContext);
            }
        }
        return ok;
    }

    /** `yield` targets the nearest value `for`/switch, never through a lambda boundary */
    private static void checkYieldsCrossLambda(JNode n, HLJCompilerContext compilerContext) {
        if (n instanceof HNThrow && ((HNThrow) n).isYield()) {
            compilerContext.getLog().jerror("HL-E-YIELD-LAMBDA", "yield", ((HNThrow) n).getStartToken(),
                    "yield cannot cross a lambda boundary");
            return;
        }
        if (n instanceof HNLambdaExpression
                || (n instanceof HNFor && ((HNFor) n).isExpressionMode())
                || (n instanceof HNSwitch && ((HNSwitch) n).isExpressionMode())) {
            return;
        }
        for (JNode child : n.getChildrenNodes()) {
            if (child != null) {
                checkYieldsCrossLambda(child, compilerContext);
            }
        }
    }

    protected boolean onIdentifier(HNIdentifier node, HLJCompilerContext compilerContext) {
        switch (node.fullChildInfo()) {
            case "HNOpDot:right": {
                HNode dotBase = (HNode) ((HNOpDot) node.getParentNode()).getLeft();
                return onIdentifierWithoutPars(node, dotBase, compilerContext);
            }
            case "HNParsPostfix:left": {
                //will be processed later
                return true;
            }
            default: {
                return onIdentifierWithoutPars(node, null, compilerContext);
            }
        }
    }

    protected boolean onOpDot(HNOpDot n, HLJCompilerContext compilerContext) {
        HNode left = (HNode) n.getLeft();
        HNode right = (HNode) n.getRight();
        setElement(n, right.getElement());
        if (n.getElement() == null || n.getElement().getTypePattern() == null) {
            return false;
        }
        return true;
    }

    private void setElement(HNode node, HNElement element) {
        if (element == null) {
            throw new NullPointerException();
        }
        node.setElement(element);
    }

    protected void processProjectReplay(HProject project, HOptions options) {
        if (!replays.isEmpty()) {
            while (true) {
                LOG.log(Level.FINE, "processing " + replays.size() + " nodes");
                List<HLJCompilerContext> oldRedos = new ArrayList<>(replays);
                replays.clear();
                int progress = 0;
                for (Iterator<HLJCompilerContext> iterator = oldRedos.iterator(); iterator.hasNext();) {
                    HLJCompilerContext ctx = iterator.next();
                    if (processCompilerStage0(ctx)) {
                        iterator.remove();
                        progress++;
                    }
                }
                if (progress == 0) {
                    //this will happen if there is recursive inference...
                    showFinalErrors = true;
                    oldRedos = new ArrayList<>(replays);
                    replays.clear();
                    for (Iterator<HLJCompilerContext> iterator = oldRedos.iterator(); iterator.hasNext();) {
                        HLJCompilerContext ctx = iterator.next();
                        if (processCompilerStage0(ctx)) {
                            iterator.remove();
                            progress++;
                        }
                    }
                    break;
                } else if (replays.isEmpty()) {
                    break;
                }
            }
        }
    }

    public boolean processCompilerStage0(JCompilerContext compilerContextBase) {
        HNode node = (HNode) compilerContextBase.getNode();
        HLJCompilerContext compilerContext = (HLJCompilerContext) compilerContextBase;
        boolean succeeded = true;
        try {
            try {
                if (!processCompilerStageCurrent((HNode) node, compilerContext)) {
                    succeeded = false;
                }
            } catch (HMissingLinkageException hmle) {
                succeeded = false;
            }
//            System.out.println("HLCStage05CallResolver.processCompilerStage " + compilerContext.path().getPathString()
//                    + " : " + ((HNode) compilerContext.node()).getElement()
//                    + " : " + JToken.escapeString(compilerContext.node().toString()));
            if (!succeeded) {
                replays.add(compilerContext);
            }
            return succeeded;
        } catch (Exception ex) {
            LOG.log(Level.FINE, "unexpected error : " + ex.toString(), ex);
            if (System.getProperty("hl.debug") != null) {
                ex.printStackTrace();
            }
            compilerContext.getLog().jerror("S000", "unexpected error", compilerContext.getNode().getStartToken(), ex.toString());
            throw ex;
        }
    }

    public boolean processCompilerStage(JCompilerContext compilerContextBase) {
//        boolean succeeded = true;
        HNode node = (HNode) compilerContextBase.getNode();
        if (node.id() == HNNodeId.H_DECLARE_META_PACKAGE && !inPreprocessor) {
            //do not go further
            return true;
        }
        if (!processAllNextCompilerStage(compilerContextBase)) {
            //succeeded=false;
        }
        return /*succeeded && */ processCompilerStage0(compilerContextBase);
    }

    @Override
    public boolean isRequiredCheck(HProject project, HOptions options) {
        return super.isRequiredCheck(project, options) && project.log().isSuccessful();
    }

    protected void processProjectMain(HProject project, HOptions options) {
        super.processProjectMain(project, options);
        processProjectReplay(project, options);
    }

    /////////////////////////////////////////////////////////////////////////////////////////////////
    // CHECK
    /////////////////////////////////////////////////////////////////////////////////////////////////
    public boolean processCompilerStageCurrentCheck(HNode node, HLJCompilerContext compilerContext) {
        String simpleName = node.getClass().getSimpleName();
        if (node.getElement() == null) {
            compilerContext.getLog().jerror("X000", null, node.getStartToken(), "node.getElement()==null for " + simpleName);
        } else {
            HNElement element = node.getElement();
            switch (element.getKind()) {
                case CONSTRUCTOR: {
                    if (element.getTypePattern() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementConstructor.getTypeOrLambda()==null for " + simpleName);
                    }
                    HNElementConstructor c = (HNElementConstructor) element;
                    if (c.getInvokable() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementConstructor.getInvokable()==null for " + simpleName);
                    }
                    if (c.getDeclaringType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementConstructor.getDeclaringType()==null for " + simpleName);
                    }
//                    if(node.getType()==null){
//                        compilerContext.log().error("X000","node.getType()==null for "+simpleName,node.startToken());
//                    }
                    break;
                }
                case METHOD: {
                    HNElementMethod c = (HNElementMethod) element;
                    if (element.getTypePattern() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementMethod.getTypeOrLambda()==null for " + simpleName);
                    }
                    if (c.getInvokable() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementMethod.getInvokable()==null for " + simpleName);
                    }
//                    if(c.getDeclaringType()==null){
//                        compilerContext.log().error("X000","HNElementMethod.getDeclaringType()==null for "+simpleName,node.startToken());
//                    }
                    if (c.getReturnType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementMethod.getReturnType()==null for " + simpleName);
                    }
//                    if(node.getType()==null){
//                        compilerContext.log().error("X000","node.getType()==null for "+simpleName,node.startToken());
//                    }
                    break;
                }
                case FIELD: {
                    HNElementField c = (HNElementField) element;
                    if (element.getTypePattern() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementField.getTypeOrLambda()==null for " + simpleName);
                    }
                    if (c.getField() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementField.getField()==null for " + simpleName);
                    }
                    if (c.getDeclaringType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementField.getDeclaringType()==null for " + simpleName);
                    }
                    if (c.getType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementField.getType()==null for " + simpleName);
                    }
//                    if(node.getType()==null){
//                        compilerContext.log().error("X000","node.getType()==null for "+simpleName,node.startToken());
//                    }
                    break;
                }
                case EXPR: {
                    HNElementExpr c = (HNElementExpr) element;
                    if (element.getTypePattern() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementExpr.getTypeOrLambda()==null for " + simpleName);
                    }
                    if (c.getType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementExpr.getType()==null for " + simpleName);
                    }
//                    if(node.getType()==null){
//                        compilerContext.log().error("X000","node.getType()==null for "+simpleName,node.startToken());
//                    }
                    break;
                }
                case LOCAL_VAR: {
                    HNElementLocalVar c = (HNElementLocalVar) element;
                    if (element.getTypePattern() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementLocalVar.getTypeOrLambda()==null for " + simpleName);
                    }
                    if (c.getType() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementLocalVar.getType()==null for " + simpleName);
                    }
//                    if(node.getType()==null){
//                        compilerContext.log().error("X000","node.getType()==null for "+simpleName,node.startToken());
//                    }
                    break;
                }
                case TYPE: {
                    HNElementType c = (HNElementType) element;
                    if (c.getValue() == null) {
                        compilerContext.getLog().jerror("X000", null, node.getStartToken(), "HNElementType.getType()==null for " + simpleName);
                    }
                    break;
                }
            }
        }
        return true;
    }

}
