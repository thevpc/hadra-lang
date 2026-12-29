package net.hl.compiler.ext.builtin;

import net.hl.compiler.ext.*;

/**
 * `@immutable`: the instances never change after construction. The fields of the primary constructor are `@final`; a body field
 * must be too (the dialect front end already refuses an assignment to it); no setter may exist, and a property of the type is read-only:
 * the property machinery asks {@link #allowsSetters(HExtType)} before it makes a setter.
 */
public final class HImmutableExtension implements HTypeExtension {
    @Override
    public String annotation() {
        return "immutable";
    }

    @Override
    public boolean finalFields(HExtType type) {
        return true;
    }

    /** the question a property implementation asks: an immutable type has no setters, whatever the property declares */
    public static boolean allowsSetters(HExtType type) {
        return !type.has("immutable") && !type.has("value");
    }

    @Override
    public void check(HExtType type) {
        for (HExtField f : type.fields()) {
            if (!f.fromPrimary() && !f.synthetic() && !f.isFinal()) {
                throw new IllegalStateException("HL-E-IMMUTABLE: field `" + f.name() + "` of the @immutable type " + type.name() + " must be final; write @final");
            }
        }
        for (HExtField f : type.fields()) {
            String n = f.name();
            String setter = "set" + Character.toUpperCase(n.charAt(0)) + n.substring(1);
            if (type.declares(setter, 1)) {
                throw new IllegalStateException("HL-E-IMMUTABLE: " + type.name() + " is @immutable and cannot have the setter `" + setter + "`");
            }
        }
    }
}
