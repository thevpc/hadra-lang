package net.hl.compiler.core.invokables;

import net.hl.compiler.index.AnnInfo;
import net.hl.compiler.index.HIndexedClass;
import net.hl.compiler.index.HIndexedMethod;
import net.hl.compiler.index.HIndexer;
import net.thevpc.jeep.*;
import net.thevpc.jeep.impl.functions.JSignature;
import net.thevpc.jeep.impl.types.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

public class JMethodFromIndex extends DefaultJRawMethod {
    private HIndexedMethod method;
    private HIndexer indexer;

    public JMethodFromIndex(HIndexedMethod method, JType declaringType, HIndexer indexer, JTypes types) {
        this.method = method;
        this.indexer = indexer;
        setSourceName(method.getSource());
        // the method's own type parameters exist before its signature is resolved (fun <T> T first(List<T> l))
        String[] tpn = method.getTypeParameters();
        net.thevpc.jeep.JTypeVariable[] mvars = new net.thevpc.jeep.JTypeVariable[tpn.length];
        for (int i = 0; i < mvars.length; i++) {
            JType[] bound = new JType[]{types.forName("java.lang.Object")};
            String[] bn = method.getTypeParameterBounds(i);
            if (bn.length > 0) {
                JType[] resolved = new JType[bn.length];
                boolean all = true;
                for (int k = 0; k < bn.length; k++) {
                    resolved[k] = types.forNameOrNull(bn[k]);
                    all &= resolved[k] != null;
                }
                if (all) {
                    bound = resolved;
                }
            }
            mvars[i] = (net.thevpc.jeep.JTypeVariable) ((net.thevpc.jeep.impl.JTypesSPI) types).createVarType0(tpn[i], new JType[0], bound, null);
        }
        if (mvars.length > 0) {
            setTypeParameters(mvars);
        }
        // a default method is a method with a body declared by an interface; without this a functional
        // interface like Function (one abstract method, two defaults) looks like it has three abstract ones
        boolean hasMod = false;
        boolean isAbstractMod = false;
        boolean isStaticMod = false;
        for (AnnInfo a : method.getAnnotations()) {
            hasMod |= a.getName().equals("public");
            isAbstractMod |= a.getName().equals("abstract");
            isStaticMod |= a.getName().equals("static");
        }
        setDefaultMethod(declaringType != null && declaringType.isInterface() && !isAbstractMod && !isStaticMod);
        setDefaultValue(null);
        setArgNames(method.getParameterNames());
        setDeclaringType(declaringType);
        // a source method without a declared return type is indexed with a blank one: its type is
        // inferred later, so at index time there is no type (null), never a guess
        String rt = method.getReturnType();
        setGenericReturnType(rt == null || rt.trim().isEmpty() ? null : resolve(rt, declaringType, types, mvars));
        String[] pts = method.getParameterTypes();
        JType[] pargs = new JType[pts.length];
        for (int i = 0; i < pargs.length; i++) {
            pargs[i] = resolve(pts[i], declaringType, types, mvars);
        }
        setGenericSignature(JSignature.of(method.getName(), pargs));
        modifiers.addSupplier(new Supplier<List<JModifier>>() {
            @Override
            public List<JModifier> get() {
                List<JModifier> all=new ArrayList<JModifier>();
                for (AnnInfo annotation : method.getAnnotations()) {
                    if (annotation.getName().equals(annotation.getName().toLowerCase())) {
                        all.add(new JPrimitiveModifier(annotation.getName()));
                    }
                }
                return all;
            }
        });
        annotations.addSupplier(new  Supplier<List<JAnnotationInstance>>() {
            @Override
            public List<JAnnotationInstance> get() {
                List<JAnnotationInstance> all=new ArrayList<>();
                for (AnnInfo annotation : method.getAnnotations()) {
                    all.add(new JAnnotationInstanceFromIndex(annotation, indexer, types));
                }
                return all;
            }
        });
    }

    @Override
    public Object invoke(JInvokeContext context) {
        throw new IllegalArgumentException("Not invokable");
    }

    /** a name that is a type parameter of the declaring class (T) is that variable, any other is looked up */
    static JType resolve(String name, JType declaringType, JTypes types, net.thevpc.jeep.JTypeVariable[] methodVars) {
        return ScopedTypeNames.resolve(name, n -> {
            for (net.thevpc.jeep.JTypeVariable v : methodVars) {
                if (v.getName().equals(n)) {
                    return v;
                }
            }
            if (declaringType != null) {
                for (net.thevpc.jeep.JTypeVariable v : declaringType.getTypeParameters()) {
                    if (v.getName().equals(n)) {
                        return v;
                    }
                }
            }
            return null;
        }, types);
    }

    @Override
    public boolean isPublic() {
        return Arrays.stream(method.getAnnotations()).anyMatch(x -> x.getName().equals("public"));
    }

    @Override
    public boolean isAbstract() {
        return Arrays.stream(method.getAnnotations()).anyMatch(x -> x.getName().equals("abstract"));
    }

    @Override
    public boolean isStatic() {
        return Arrays.stream(method.getAnnotations()).anyMatch(x -> x.getName().equals("static"));
    }
}
