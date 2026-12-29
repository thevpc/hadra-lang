package net.hl.compiler.ext.builtin;

import net.hl.compiler.ext.*;

import java.util.ArrayList;
import java.util.List;

/**
 * `@builder`: a nested `Builder` type with one fluent setter per field, `build()`, and both conversions: `T.builder()`,
 * `Builder.from(t)` and `t.toBuilder()`. The builder covers the fields of the primary constructor (it builds through it); a type with
 * no primary constructor is built through its no-argument constructor and its non-final fields.
 */
public final class HBuilderExtension implements HTypeExtension {
    @Override
    public String annotation() {
        return "builder";
    }

    @Override
    public void check(HExtType type) {
        if (!type.typeParameters().isEmpty()) {
            throw new IllegalStateException("HL-E-BUILDER: " + type.name() + " is generic: @builder does not handle type parameters yet");
        }
        if (type.hasPrimaryConstructor() && !type.constructorOnlyParameters().isEmpty()) {
            throw new IllegalStateException("HL-E-BUILDER: " + type.name() + " has constructor-only parameters (" + type.constructorOnlyParameters()
                    + "): a builder could not convert a " + type.name() + " back; make them fields");
        }
        if (!type.hasPrimaryConstructor()) {
            for (HExtField f : type.fields()) {
                if (f.isFinal() && !f.synthetic()) {
                    throw new IllegalStateException("HL-E-BUILDER: `" + f.name() + "` of " + type.name()
                            + " is final and has no primary constructor to set it: declare the fields as primary parameters");
                }
            }
        }
        if (type.declares("builder", 0) || type.declares("toBuilder", 0)) {
            throw new IllegalStateException("HL-E-BUILDER: " + type.name() + " declares `builder` or `toBuilder` itself");
        }
    }

    @Override
    public List<String> members(HExtType type) {
        List<HExtField> fs = new ArrayList<>();
        for (HExtField f : type.hasPrimaryConstructor() ? type.primaryFields() : type.fields()) {
            if (!f.synthetic()) {
                fs.add(f);
            }
        }
        String t = type.name();
        List<String> out = new ArrayList<>();
        out.add("@static fun Builder builder() -> Builder();");
        out.add("fun Builder toBuilder() -> Builder.from(this);");
        StringBuilder b = new StringBuilder("@static type class Builder() {\n");
        for (HExtField f : fs) {
            b.append("    var ").append(f.type()).append(" ").append(f.name()).append(";\n");
        }
        for (HExtField f : fs) {
            b.append("    fun Builder ").append(f.name()).append("(").append(f.type()).append(" v) { this.").append(f.name()).append(" = v; return this; }\n");
        }
        b.append("    @static fun Builder from(").append(t).append(" o) { var b = Builder();");
        for (HExtField f : fs) {
            b.append(" b.").append(f.name()).append(" = o.").append(f.name()).append(";");
        }
        b.append(" return b; }\n");
        b.append("    fun ").append(t).append(" build() { ");
        if (type.hasPrimaryConstructor()) {
            b.append("return ").append(t).append("(");
            for (int i = 0; i < fs.size(); i++) {
                b.append(i > 0 ? ", " : "").append(fs.get(i).name());
            }
            b.append("); }\n");
        } else {
            b.append("var r = ").append(t).append("();");
            for (HExtField f : fs) {
                b.append(" r.").append(f.name()).append(" = ").append(f.name()).append(";");
            }
            b.append(" return r; }\n");
        }
        out.add(b.append("}").toString());
        return out;
    }
}
