package net.hl.compiler.ext;

import java.util.Set;

/**
 * An instance field of a type as an extension sees it: a field declared in the body, a field made by a primary-constructor
 * parameter, or (when the language has them) the implicit backing field of a property. Extensions never need to know which:
 * {@link #synthetic()} only tells that no source text declares it.
 */
public final class HExtField {
    private final String name;
    private final String type;
    private final boolean isFinal;
    private final boolean synthetic;
    private final boolean fromPrimary;
    private final Set<String> annotations;

    public HExtField(String name, String type, boolean isFinal, boolean synthetic, boolean fromPrimary, Set<String> annotations) {
        this.name = name;
        this.type = type;
        this.isFinal = isFinal;
        this.synthetic = synthetic;
        this.fromPrimary = fromPrimary;
        this.annotations = annotations;
    }

    public String name() {
        return name;
    }

    /** the type as written in the source (`Int`, `List<String>`): generated members are source too, so they use it as it is */
    public String type() {
        return type;
    }

    public boolean isFinal() {
        return isFinal;
    }

    /** true for the backing field of a property: it exists in the generated class only */
    public boolean synthetic() {
        return synthetic;
    }

    /** true when the field is a parameter of the primary constructor */
    public boolean fromPrimary() {
        return fromPrimary;
    }

    public boolean isArray() {
        return type.endsWith("]");
    }

    public boolean has(String annotation) {
        return annotations.contains(annotation);
    }

    /** `@exclude` keeps a field out of what extensions generate from the fields (`toString`, `equals`, `hashCode`, …) */
    public boolean excluded() {
        return has("exclude");
    }
}
