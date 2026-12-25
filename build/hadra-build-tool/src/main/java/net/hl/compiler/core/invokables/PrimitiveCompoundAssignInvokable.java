package net.hl.compiler.core.invokables;

import net.thevpc.jeep.*;
import net.thevpc.jeep.core.AbstractJFunction;
import net.thevpc.jeep.impl.functions.JSignature;
import net.thevpc.jeep.util.JTypeUtils;

import java.util.Objects;

/**
 * {@code a op= b} on primitives. It is Java's own compound assignment, which narrows the result back
 * to the type of {@code a} ({@code byte b; b += 1} is legal), so it is emitted as is rather than
 * rewritten to {@code a = a op b}, which would need a cast and evaluate {@code a} twice.
 */
public class PrimitiveCompoundAssignInvokable extends AbstractJFunction {
    private final JSignature sig;
    private final JType returnType;
    private final String op;

    public PrimitiveCompoundAssignInvokable(JTypes types, String op, JType leftType) {
        super(types);
        if (!isCompoundAssign(op)) {
            throw new IllegalArgumentException("Unsupported compound assignment " + op);
        }
        this.op = op;
        this.returnType = leftType;
        this.sig = JSignature.of("primitiveCompoundAssign", JTypeUtils.forObject(types), JTypeUtils.forObject(types));
    }

    public static boolean isCompoundAssign(String op) {
        switch (op) {
            case "+=":
            case "-=":
            case "*=":
            case "/=":
            case "%=":
            case "&=":
            case "|=":
            case "^=":
            case "<<=":
            case ">>=":
            case ">>>=":
                return true;
        }
        return false;
    }

    public String getOp() {
        return op;
    }

    @Override
    public Object invoke(JInvokeContext context) {
        throw new UnsupportedOperationException("compound assignment is a code generation form: " + op);
    }

    @Override
    public JSignature getSignature() {
        return sig;
    }

    @Override
    public JType getReturnType() {
        return returnType;
    }

    @Override
    public String getName() {
        return "primitiveCompoundAssign";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PrimitiveCompoundAssignInvokable that = (PrimitiveCompoundAssignInvokable) o;
        return op.equals(that.op) && Objects.equals(returnType, that.returnType);
    }

    @Override
    public int hashCode() {
        return Objects.hash(op, returnType);
    }

    @Override
    public String getSourceName() {
        return "<runtime>";
    }
}
