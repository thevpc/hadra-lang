package net.hl.compiler.core.invokables;

import net.hl.compiler.index.*;
import net.thevpc.jeep.*;
import net.thevpc.jeep.core.JStaticObject;
import net.thevpc.jeep.core.types.DefaultJField;
import net.thevpc.jeep.impl.JTypesSPI;
import net.thevpc.jeep.impl.types.DefaultJModifierList;
import net.thevpc.jeep.impl.types.DefaultJType;
import net.thevpc.jeep.impl.types.JAnnotationInstanceList;
import net.thevpc.jeep.impl.types.JModifierList;
import net.thevpc.jeep.impl.types.host.AbstractJType;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class JTypeFromHIndex extends DefaultJType {
    private final HIndexer indexer;
    private final HIndexedClass hType;
    private volatile boolean superResolved;
    private final JTypes ownerTypes;

    public JTypeFromHIndex(HIndexedClass hType, JType declaringType, HIndexer indexer, JTypes types) {
        super(hType.getFullName(),JTypeKind.CLASS, declaringType,types);
        this.hType = hType;
        this.ownerTypes = types;
        this.indexer = indexer;
        setSourceName(hType.getSource());
        String[] tps = hType.getTypeParameters();
        if (tps.length > 0) {
            JType object = types.forName("java.lang.Object");
            net.thevpc.jeep.JTypeVariable[] vs = new net.thevpc.jeep.JTypeVariable[tps.length];
            for (int i = 0; i < vs.length; i++) {
                vs[i] = new BoundFromIndexVariable(tps[i], i, object, this, types);
            }
            setTypeParameters(vs);
        }
        addOnPostRegister(new Runnable() {
            @Override
            public void run() {
                List<JType> superTypes = resolveParents();
                if(!superTypes.isEmpty()){
                    setSuperType(superTypes.get(0));
                }
            }
        });
        interfaces.addSupplier(new Supplier<List<JType>>() {
            @Override
            public List<JType> get() {
                List<JType> superTypes = resolveParents();
                if(!superTypes.isEmpty()){
                    if(superTypes.get(0).isInterface()){
                        return superTypes;
                    }
                    superTypes.remove(0);
                }
                return superTypes;
            }
        });
        constructors.addSupplier(new Supplier<List<JConstructor>>() {
            @Override
            public List<JConstructor> get() {
                Set<HIndexedConstructor> hIndexedMethod = indexer.searchConstructors(getName());
                List<JConstructor> all = new ArrayList<>();
                for (HIndexedConstructor m : hIndexedMethod) {
                    all.add(new JConstructorFromIndex(m, JTypeFromHIndex.this, indexer, types));
                }
                return all;
            }
        });
        fields.addSupplier(new Supplier<List<JField>>() {
            @Override
            public List<JField> get() {
                List<JField> fields = new ArrayList<>();
                for (HIndexedField fullName : indexer.searchFields(getName(), null, false)) {
                    JFieldFromIndex a = new JFieldFromIndex(fullName, JTypeFromHIndex.this, indexer, getTypes());
                    fields.add(a);
                }
                return fields;
            }
        });
        methods.addSupplier(new Supplier<List<JMethod>>() {
            @Override
            public List<JMethod> get() {
                Set<HIndexedMethod> hIndexedMethod = indexer.searchMethods(getName(), null, true);
                List<JMethod> all = new ArrayList<>();
                for (HIndexedMethod m : hIndexedMethod) {
                    all.add(new JMethodFromIndex(m, JTypeFromHIndex.this, indexer, types));
                }
                return all;
            }
        });
        modifiers.addSupplier(new Supplier<List<JModifier>>() {
            @Override
            public List<JModifier> get() {
                List<JModifier> e=new ArrayList<>();
                for (AnnInfo annotation : hType.getAnnotations()) {
                    if (annotation.getName().equals(annotation.getName().toLowerCase())) {
                        e.add(new JPrimitiveModifier(annotation.getName()));
                    }
                }
                return e;
            }
        });
        annotations.addSupplier(new  Supplier<List<JAnnotationInstance>>() {
            @Override
            public List<JAnnotationInstance> get() {
                List<JAnnotationInstance> a=new ArrayList<>();
                for (AnnInfo annotation : hType.getAnnotations()) {
                    a.add(new JAnnotationInstanceFromIndex(annotation, indexer, types));
                }
                return a;
            }
        });
        addExports(hType.getExports());
    }

    /**
     * The superclass is resolved on first use, not in a post-register hook: a second instance of
     * the same class (the registry keeps the first) never receives that hook and would have no
     * supertype at all, so Number would not be assignable from Integer.
     */
    /**
     * A parent of a source class is indexed as written ({@code Shape}); it is looked up as written, then
     * in the class's own package. A parent that cannot be found is left out here: reporting it is the job of
     * the definition resolver, which has the source position.
     */
    HIndexedClass getHType() {
        return hType;
    }

    /**
     * A type parameter whose bound ({@code B extends Number}) is known only after the class declaration has
     * been resolved. The bound is read from the shared index entry, so every model of the class (one per
     * types context) sees it, whichever of them resolved it.
     */
    private static class BoundFromIndexVariable extends net.thevpc.jeep.impl.types.DefaultJTypeVariable {
        private final int index;
        private final JType object;
        private final JTypeFromHIndex owner;

        BoundFromIndexVariable(String name, int index, JType object, JTypeFromHIndex owner, JTypes types) {
            super(name, new JType[0], new JType[]{object}, owner, types);
            this.index = index;
            this.object = object;
            this.owner = owner;
        }

        @Override
        public JType[] upperBounds() {
            String[] names = owner.hType.getTypeParameterBounds(index);
            if (names == null || names.length == 0) {
                return super.upperBounds();
            }
            JType[] out = new JType[names.length];
            for (int i = 0; i < out.length; i++) {
                JType t = owner.ownerTypes.forNameOrNull(names[i]);
                out[i] = t == null ? object : t;
            }
            return out;
        }
    }

    private List<JType> resolveParents() {
        String[] names = hType.getSuperTypes();
        List<JType> out = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            String parentName = names[i];
            String args = hType.getSuperTypeArguments(i);
            int lt = parentName.indexOf('<');
            if (lt > 0 && parentName.endsWith(">")) {
                // an entry spelled `pkg.Repo<T>` carries its arguments in the name
                if (args.isEmpty()) {
                    args = parentName.substring(lt + 1, parentName.length() - 1);
                }
                parentName = parentName.substring(0, lt);
            }
            JType t = resolveParent(parentName);
            if (t == null) {
                continue;
            }
            if (!args.isEmpty()) {
                // `: Visitor<Integer>`: the supertype keeps its arguments, so a generic method bound through it infers them
                try {
                    List<JType> as = new ArrayList<>();
                    int depth = 0;
                    int from = 0;
                    for (int k = 0; k <= args.length(); k++) {
                        char c = k < args.length() ? args.charAt(k) : ',';
                        if (c == '<') {
                            depth++;
                        } else if (c == '>') {
                            depth--;
                        } else if (c == ',' && depth == 0) {
                            String a = args.substring(from, k).trim();
                            from = k + 1;
                            JType at = null;
                            // an own type variable wins over any type of the same simple name (`: Repo<T>`)
                            for (net.thevpc.jeep.JTypeVariable v : getTypeParameters()) {
                                if (v.getName().equals(a)) {
                                    at = v;
                                }
                            }
                            if (at == null) {
                                at = a.indexOf('<') >= 0 ? null : resolveParent(a);
                            }
                            if (at == null) {
                                as = null;
                                break;
                            }
                            as.add(at);
                        }
                    }
                    if (as != null && !as.isEmpty()) {
                        t = t.parametrize(as.toArray(new JType[0]));
                    }
                } catch (RuntimeException ignore) {
                    // the raw supertype stays
                }
            }
            out.add(t);
        }
        return out;
    }

    private JType resolveParent(String name) {
        JType t = ownerTypes.forNameOrNull(name);
        if (t == null && !name.contains(".") && hType.getPackageName() != null && !hType.getPackageName().isEmpty()) {
            t = ownerTypes.forNameOrNull(hType.getPackageName() + "." + name);
        }
        if (t == null && !name.contains(".")) {
            // java.lang is imported by every source (`class Failure : RuntimeException`)
            t = ownerTypes.forNameOrNull("java.lang." + name);
        }
        return t;
    }

    @Override
    public JType getSuperType() {
        if (!superResolved) {
            superResolved = true;
            String[] sts = hType.getSuperTypes();
            if (sts.length > 0) {
                JType first = resolveParent(sts[0]);
                if (first != null && !first.isInterface()) {
                    setSuperType(first);
                }
            }
            // a class without a declared superclass extends Object (getClass, toString, equals...); an interface does not
            if (super.getSuperType() == null && !isInterface() && !"java.lang.Object".equals(getName())) {
                JType object = ownerTypes.forNameOrNull("java.lang.Object");
                if (object != null) {
                    setSuperType(object);
                }
            }
        }
        return super.getSuperType();
    }

    @Override
    public boolean isPublic() {
        return Arrays.stream(hType.getAnnotations()).anyMatch(x -> x.getName().equals("public"));
    }

    @Override
    public boolean isStatic() {
        return Arrays.stream(hType.getAnnotations()).anyMatch(x -> x.getName().equals("static"));
    }

    @Override
    public String[] getExports() {
        return hType.getExports();
    }

    @Override
    public boolean isInterface() {
        return Arrays.stream(hType.getAnnotations()).anyMatch(x -> x.getName().equals("interface") || x.getName().equals("annotation"));
    }

}
