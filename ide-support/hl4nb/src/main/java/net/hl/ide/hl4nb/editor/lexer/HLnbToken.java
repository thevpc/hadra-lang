package net.hl.ide.hl4nb.editor.lexer;

import java.util.Objects;
import org.netbeans.api.lexer.TokenId;

/**
 * A NetBeans token id backed by a HadraLang/Jeep token definition.
 *
 * Token ordinals are the original Jeep token ids so that diagnostics, parser
 * tokens and lexer tokens stay easy to correlate while debugging.
 */
public final class HLnbToken implements TokenId {

    private final int ordinal;
    private final String category;
    private final String name;

    public HLnbToken(int ordinal, String category, String name) {
        this.ordinal = ordinal;
        this.category = category;
        this.name = name;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public int ordinal() {
        return ordinal;
    }

    @Override
    public String primaryCategory() {
        return category;
    }

    @Override
    public int hashCode() {
        return Integer.hashCode(ordinal);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof HLnbToken)) {
            return false;
        }
        HLnbToken other = (HLnbToken) obj;
        return ordinal == other.ordinal && Objects.equals(name, other.name);
    }

    @Override
    public String toString() {
        return "HLnbToken{" + "ordinal=" + ordinal + ", category=" + category + ", name=" + name + '}';
    }
}
