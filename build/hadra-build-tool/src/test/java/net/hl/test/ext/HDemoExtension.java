package net.hl.test.ext;

import java.util.List;
import net.hl.compiler.ext.HExtType;
import net.hl.compiler.ext.HTypeExtension;

/** A third-party extension, the way the next ones are written: wired into the files that import its package. */
public final class HDemoExtension implements HTypeExtension {
    @Override
    public String annotation() {
        return "demo";
    }

    @Override
    public String pack() {
        return "net.hl.lang";// a package the compiler indexes: a real extension lives in the package of its jar, which a `def module` dependency brings in
    }

    @Override
    public List<String> members(HExtType type) {
        return List.of("fun String demo() -> \"demo of " + type.name() + " with " + type.fields().size() + " fields\";");
    }
}
