package net.thevpc.hl.test;

import net.hl.compiler.parser.HLosslessCST;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TestLosslessCST {
    @Test
    public void tokensRebuildTheSourceByteForByteAndEditsReparse() {
        String src = "// heading\r\n@future type X = ?;\nvar s = \"a\\\"b\";\n"
                + "/* block\n comment */\nvar t = \"\"\"\n  hi  \n\"\"\";\nlet \u2A2F = 1;\n";
        HLosslessCST.Document doc = HLosslessCST.parse(src);
        Assertions.assertEquals(src, doc.text());
        Assertions.assertEquals(src, doc.toText(), "every trivia/token byte round-trips");
        boolean comment = false;
        boolean string = false;
        boolean opaqueOperator = false;
        for (HLosslessCST.Token t : doc.tokens()) {
            comment |= t.kind == HLosslessCST.Kind.COMMENT;
            string |= t.kind == HLosslessCST.Kind.STRING;
            opaqueOperator |= t.text.equals("\u2A2F") && t.kind == HLosslessCST.Kind.PUNCTUATION;
        }
        Assertions.assertTrue(comment && string && opaqueOperator, doc.tokens().toString());
        HLosslessCST.Token x = doc.tokenAt(src.indexOf("X"));
        Assertions.assertNotNull(x);
        Assertions.assertEquals(2, x.line);
        Assertions.assertEquals(14, x.column);
        HLosslessCST.Document edited = doc.edit(src.indexOf("X"), src.indexOf("X") + 1, "Y");
        Assertions.assertEquals(src.replace("type X", "type Y"), edited.text());
        Assertions.assertEquals(edited.text(), edited.toText());
        Assertions.assertEquals("Y", edited.tokenAt(src.indexOf("X")).text);
    }
}
