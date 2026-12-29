package net.hl.compiler.ext.builtin;

import net.hl.compiler.ext.*;

import java.util.List;

/**
 * `@value`: a type without identity, emitted as a Java record. The record gives the accessors, `equals`, `hashCode` and `toString`
 * over the components; this extension makes it {@link net.hl.lang.ValueObject} (which `===` looks for) and refuses what a record cannot hold.
 */
public final class HValueExtension implements HTypeExtension {
    @Override
    public String annotation() {
        return "value";
    }

    @Override
    public java.util.Collection<String> implies() {
        return List.of("immutable");
    }

    @Override
    public void check(HExtType type) {
        if (!type.hasPrimaryConstructor() || type.primaryFields().isEmpty()) {
            throw new IllegalStateException("HL-E-VALUE: " + type.name() + " is @value and needs a primary constructor with at least one field: `@value type " + type.name() + "(Int x)`");
        }
        if (!type.constructorOnlyParameters().isEmpty()) {
            throw new IllegalStateException("HL-E-VALUE: @value " + type.name() + " has constructor-only parameters (" + type.constructorOnlyParameters() + "): every parameter is a component");
        }
        for (HExtField f : type.fields()) {
            if (!f.fromPrimary() && !f.synthetic()) {
                throw new IllegalStateException("HL-E-VALUE: @value " + type.name() + " is a record: the field `" + f.name() + "` must be a parameter of the primary constructor");
            }
        }
    }

    @Override
    public List<String> interfaces(HExtType type) {
        return List.of("net.hl.lang.ValueObject");
    }

    @Override
    public boolean finalFields(HExtType type) {
        return true;
    }
}
