package net.hl.compiler.core.types;

import net.hl.compiler.core.invokables.JTypeFromHIndex;
import net.hl.compiler.index.HIndexedClass;
import net.hl.compiler.index.HIndexer;
import net.thevpc.jeep.*;
import net.thevpc.jeep.impl.types.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public class HLJTypes extends DefaultJTypes {
    private HIndexer indexer;

    public HLJTypes(JContext context, ClassLoader classLoader) {
        super(context, classLoader);
        forName("null").addAnnotation(HType.PUBLIC);
    }

    public HIndexer getIndexer() {
        return indexer;
    }

    public JType getRegisteredOrAliasCurrent(String jt, boolean checkAliases, boolean checkTypes) {
        JType jType = super.getRegisteredOrAliasCurrent(jt, checkAliases, checkTypes);
        if (jType != null) {
            return jType;
        }
        if (indexer != null) {
            HIndexedClass hIndexedClass = indexer.searchType(jt);
            if (hIndexedClass != null && indexer.isSdkSource(hIndexedClass.getSource())) {
                // A platform class is not modelled from the index, which only knows erased signatures
                // (Function<Integer,Integer>.apply would take an Object); let the caller build it by
                // reflection, which has the generics and the boxing links of the primitives.
                return null;
            }
            if (hIndexedClass != null) {
                JTypeFromHIndex t = new JTypeFromHIndex(hIndexedClass, null, indexer, this);
                super.registerType(t);
                // registering is a no-op when the name is already taken: answer with what the registry holds,
                // never with a second object for the same class (it would have its own type variables)
                JType registered = super.getRegisteredOrAliasCurrent(jt, checkAliases, checkTypes);
                return registered != null ? registered : t;
            }
        }
        return null;
    }

    public HLJTypes setIndexer(HIndexer indexer) {
        this.indexer = indexer;
        return this;
    }

    @Override
    public JType createArrayType0(JType root, int dim) {
        return super.createArrayType0(root, dim);
    }

    @Override
    public JType createNullType0() {
        return super.createNullType0();
    }

    @Override
    public JType createMutableType0(String name, JTypeKind kind) {
        return new HType(name, kind, this);
    }

    @Override
    public JType createVarType0(String name, JType[] lowerBounds, JType[] upperBounds, JDeclaration declaration) {
        return super.createVarType0(name, lowerBounds, upperBounds, declaration);
    }

    @Override
    public JType createParameterizedType0(JType rootRaw, JType[] parameters, JType declaringType) {
        return super.createParameterizedType0(rootRaw, parameters, declaringType);
    }


    @Override
    public JType createHostType0(String name) {
        switch (name) {
            case "Object":
            case "object":
                return createHostType0(Object.class);
            case "Date":
                return createHostType0(java.util.Date.class);
            case "Character":
                return createHostType0(Character.class);
            case "String":
            case "string":
                return createHostType0(String.class);
            case "stringb":
                return createHostType0(StringBuilder.class);
            case "Int":
            case "Integer":
                return createHostType0(Integer.class);
            case "Long":
                return createHostType0(Long.class);
            case "Double":
                return createHostType0(Double.class);
            case "Float":
                return createHostType0(Float.class);
            case "Short":
                return createHostType0(Short.class);
            case "Byte":
                return createHostType0(Byte.class);
            case "Boolean":
                return createHostType0(Boolean.class);
            case "Void":
                return createHostType0(Void.class);

            case "char":
                return createHostType0(char.class);
            case "int":
                return createHostType0(int.class);
            case "long":
                return createHostType0(long.class);
            case "double":
                return createHostType0(double.class);
            case "float":
                return createHostType0(float.class);
            case "short":
                return createHostType0(short.class);
            case "byte":
                return createHostType0(byte.class);
            case "bool":
            case "boolean":
                return createHostType0(boolean.class);
            case "void":
                return createHostType0(void.class);
            case "date":
                return createHostType0(LocalDate.class);
            case "datetime":
                return createHostType0(LocalDateTime.class);
            case "time":
                return createHostType0(LocalTime.class);
        }
        ClassLoader hostClassLoader = this.hostClassLoader();
        Class<?> t = null;
        try {
            //i should replace this witch
            if (hostClassLoader == null) {
                return createHostType0(Class.forName(name));
            } else {
                return createHostType0(Class.forName(name, false, hostClassLoader));
            }
        } catch (ClassNotFoundException e) {
            //
        }
        // a nested type written with dots (java.util.Map.Entry): its binary name uses '$' for each nesting level
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1 && Character.isUpperCase(name.charAt(name.lastIndexOf('.', dot - 1) + 1))) {
            return createHostType0(name.substring(0, dot) + "$" + name.substring(dot + 1));
        }
        return null;
    }

    /**
     * A type Hadra builds itself carries what Java calls modifiers as annotations ({@link HType}),
     * while a library class (read from its class file or by reflection) carries them as modifiers.
     * Every predicate below accepts both, otherwise a library's static methods (println, the
     * operator extensions...) are filtered out as "not static".
     */
    private static boolean isPublic(List<JAnnotationInstance> annotations, List<JModifier> modifiers) {
        if (annotations.contains(HType.PUBLIC)) {
            return true;
        }
        if (annotations.contains(HType.PRIVATE) || annotations.contains(HType.PROTECTED)) {
            return false;
        }
        return !modifiers.contains(DefaultJModifierList.PRIVATE) && !modifiers.contains(DefaultJModifierList.PROTECTED);
    }

    private static boolean has(List<JAnnotationInstance> annotations, JAnnotationInstance annotation,
                               List<JModifier> modifiers, JModifier modifier) {
        return annotations.contains(annotation) || modifiers.contains(modifier);
    }

    @Override
    public boolean isPublicType(JType c) {
        return isPublic(c.getAnnotations(), c.getModifiers());
    }

    @Override
    public boolean isPublicConstructor(JConstructor c) {
        return isPublic(c.getAnnotations(), c.getModifiers());
    }

    @Override
    public boolean isPublicMethod(JMethod c) {
        return isPublic(c.getAnnotations(), c.getModifiers());
    }

    @Override
    public boolean isSyntheticMethod(JMethod c) {
        return super.isSyntheticMethod(c);
    }

    @Override
    public boolean isAbstractMethod(JMethod c) {
        return has(c.getAnnotations(), HType.ABSTRACT, c.getModifiers(), DefaultJModifierList.ABSTRACT);
    }

    @Override
    public boolean isAbstractType(JType c) {
        return has(c.getAnnotations(), HType.ABSTRACT, c.getModifiers(), DefaultJModifierList.ABSTRACT);
    }

    @Override
    public boolean isPublicField(JField c) {
        return isPublic(c.getAnnotations(), c.getModifiers());
    }

    @Override
    public boolean isStaticType(JType c) {
        return has(c.getAnnotations(), HType.STATIC, c.getModifiers(), DefaultJModifierList.STATIC);
    }

    @Override
    public boolean isStaticMethod(JMethod c) {
        return has(c.getAnnotations(), HType.STATIC, c.getModifiers(), DefaultJModifierList.STATIC);
    }

    @Override
    public boolean isStaticField(JField c) {
        return has(c.getAnnotations(), HType.STATIC, c.getModifiers(), DefaultJModifierList.STATIC);
    }

    @Override
    public boolean isFinalField(JField c) {
        return has(c.getAnnotations(), HType.FINAL, c.getModifiers(), DefaultJModifierList.FINAL);
    }

}
