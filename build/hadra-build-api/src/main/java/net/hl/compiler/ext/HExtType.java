package net.hl.compiler.ext;

import java.util.List;
import java.util.Set;

/** The view of a type declaration an {@link HTypeExtension} works on. It is read-only: an extension answers with source members, not with edits. */
public final class HExtType {
    private final String name;
    private final String typeParameters;
    private final String typeArguments;
    private final boolean record;
    private final List<HExtField> fields;
    private final List<String> ctorOnlyParameters;
    private final boolean hasPrimary;
    private final List<String> methods;
    private final Set<String> annotations;

    public HExtType(String name, String typeParameters, String typeArguments, boolean record, List<HExtField> fields,
                    List<String> ctorOnlyParameters, boolean hasPrimary, List<String> methods, Set<String> annotations) {
        this.name = name;
        this.typeParameters = typeParameters;
        this.typeArguments = typeArguments;
        this.record = record;
        this.fields = fields;
        this.ctorOnlyParameters = ctorOnlyParameters;
        this.hasPrimary = hasPrimary;
        this.methods = methods;
        this.annotations = annotations;
    }

    public String name() {
        return name;
    }

    /** `<T : X>` as written, or "" */
    public String typeParameters() {
        return typeParameters;
    }

    /** `<T>` or "" */
    public String typeArguments() {
        return typeArguments;
    }

    /** the type is emitted as a Java record (`@value`) */
    public boolean isRecord() {
        return record;
    }

    /** every non-static field, in declaration order: primary parameters first, then the body's, then synthetic ones */
    public List<HExtField> fields() {
        return fields;
    }

    /** the fields that are parameters of the primary constructor, in order (empty without a primary constructor) */
    public List<HExtField> primaryFields() {
        List<HExtField> r = new java.util.ArrayList<>();
        for (HExtField f : fields) {
            if (f.fromPrimary()) {
                r.add(f);
            }
        }
        return r;
    }

    /** names of primary parameters that are no fields (the constructor uses them and forgets them) */
    public List<String> constructorOnlyParameters() {
        return ctorOnlyParameters;
    }

    public boolean hasPrimaryConstructor() {
        return hasPrimary;
    }

    public boolean has(String annotation) {
        return annotations.contains(annotation);
    }

    /** true when the body declares a method `name` taking `parameterCount` parameters (a generated one must not clash with it) */
    public boolean declares(String method, int parameterCount) {
        return methods.contains(method + "/" + parameterCount);
    }
}
