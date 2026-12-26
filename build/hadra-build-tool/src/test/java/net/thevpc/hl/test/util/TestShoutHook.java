package net.thevpc.hl.test.util;

import net.hl.compiler.parser.HSyntaxHook;

/** a test pack hook: `shout "text"` reads a string literal itself and becomes its upper-case version, as a Java expression */
public class TestShoutHook implements HSyntaxHook {
    @Override
    public String pack() {
        return "test-shout";
    }

    @Override
    public String trigger() {
        return "shout";
    }

    @Override
    public Result expand(String text, int start) {
        int q = text.indexOf('"', start);
        if (q < 0 || !text.substring(start + 5, q).trim().isEmpty()) {
            return null;
        }
        int e = text.indexOf('"', q + 1);
        if (e < 0) {
            return null;
        }
        return new Result(e + 1, "\"" + text.substring(q + 1, e).toUpperCase() + "\"");
    }
}
