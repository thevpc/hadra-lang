package net.hl.compiler.ext.builtin;

import net.hl.compiler.ext.*;

import java.util.ArrayList;
import java.util.List;

/**
 * `@data`: `toString`, `equals` and `hashCode` over the fields, each only when the type does not declare it. Every field counts,
 * the implicit backing fields of properties included, but the ones marked `@exclude`. A record already has the three: nothing is added.
 */
public final class HDataExtension implements HTypeExtension {
    @Override
    public String annotation() {
        return "data";
    }

    @Override
    public java.util.Collection<String> markers() {
        return List.of("exclude");
    }

    @Override
    public List<String> members(HExtType type) {
        List<String> out = new ArrayList<>();
        if (type.isRecord()) {
            return out;
        }
        List<HExtField> fs = new ArrayList<>();
        for (HExtField f : type.fields()) {
            if (!f.excluded()) {
                fs.add(f);
            }
        }
        if (!type.declares("toString", 0)) {
            StringBuilder sb = new StringBuilder("fun String toString() { return \"" + type.name() + "(\"");
            for (int i = 0; i < fs.size(); i++) {
                HExtField f = fs.get(i);
                sb.append(" + \"").append(i > 0 ? ", " : "").append(f.name()).append("=\" + ")
                        .append(f.isArray() ? "net.hl.lang.HDefaults.format(" + f.name() + ")" : "java.lang.String.valueOf(" + f.name() + ")");
            }
            out.add(sb.append(" + \")\"; }").toString());
        }
        if (!type.declares("equals", 1)) {
            StringBuilder sb = new StringBuilder("fun Bool equals(Object o) { if (this === o) { return true; } "
                    + "if (o == null || o.getClass() != this.getClass()) { return false; } ");
            if (fs.isEmpty()) {
                sb.append("return true; }");
            } else {
                sb.append("var $o = (").append(type.name()).append(type.typeArguments().isEmpty() ? "" : "<?>").append(") o; return true");
                for (HExtField f : fs) {
                    sb.append(" && java.util.Objects.").append(f.isArray() ? "deepEquals(" : "equals(")
                            .append(f.name()).append(", $o.").append(f.name()).append(")");
                }
                sb.append("; }");
            }
            out.add(sb.toString());
        }
        if (!type.declares("hashCode", 0)) {
            StringBuilder sb = new StringBuilder("fun Int hashCode() { return java.util.Objects.hash(");
            for (int i = 0; i < fs.size(); i++) {
                HExtField f = fs.get(i);
                sb.append(i > 0 ? ", " : "").append(f.isArray() ? "java.util.Arrays.deepHashCode(((Object[]) [" + f.name() + "]))" : f.name());
            }
            out.add(sb.append("); }").toString());
        }
        return out;
    }
}
