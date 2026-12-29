package net.hl.compiler.ext;

import java.util.Collection;
import java.util.List;

/**
 * A compiler extension driven by an annotation on a type declaration (`@data type P(Int x)`). It is the model for the extensions that
 * follow: it never touches the AST or the text; it reads an {@link HExtType} and answers with checks and Java members, which the
 * generator adds to the class. The built-ins live in `hadra-build-ext`; they and third parties register through
 * {@link java.util.ServiceLoader} (`META-INF/services/net.hl.compiler.ext.HTypeExtension`).
 */
public interface HTypeExtension {
    /** the annotation that enables the extension, without the `@` */
    String annotation();

    /**
     * The package that provides the extension. Importing it (`import com.acme.ext.*;`, or `import com.acme.ext.Data;`) wires the
     * extension into the file: its annotation then does its work. {@code null} is the prelude, which every file has.
     */
    default String pack() {
        return null;
    }

    /** other annotations this one stands for: `@value` is `@immutable`, so the extensions of those run too */
    default Collection<String> implies() {
        return List.of();
    }

    /** further annotation names the extension reads (on fields, say); they are language markers, never JVM annotations */
    default Collection<String> markers() {
        return List.of();
    }

    /** reports a misuse by throwing `IllegalStateException("HL-E-…: …")` */
    default void check(HExtType type) {
    }

    /** Hadra source of members to add to the body (one member per element, complete; fully qualified names for anything not imported) */
    default List<String> members(HExtType type) {
        return List.of();
    }

    /** interfaces the type implements in addition (as written in a heritage clause: a qualified name) */
    default List<String> interfaces(HExtType type) {
        return List.of();
    }

    /** true to make every field of the primary constructor `@final` */
    default boolean finalFields(HExtType type) {
        return false;
    }
}
