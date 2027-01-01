package net.hl.ide.hl4nb.editor.parser;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbParserTest {

    @Test
    public void standardDialectV1IsPreparedAndMappedBack() {
        String text = "def package com.example.demo;\n\n"
                + "type Box(Int value) {\n"
                + "    fun Int twice() -> value * 2;\n"
                + "}\n";
        HLnbParser.PreparedSource prepared = HLnbParser.prepareSource(text, null);
        assertTrue(prepared.v1);
        assertTrue(prepared.compiledText.contains("class Box"), prepared.compiledText);
        int compiledMethod = prepared.compiledText.indexOf("twice");
        int originalMethod = text.indexOf("twice");
        assertTrue(compiledMethod >= 0 && originalMethod >= 0);
        assertEquals(originalMethod, prepared.mapping.toOriginal(compiledMethod));
        assertEquals(compiledMethod, prepared.mapping.toRewritten(originalMethod));
    }

    @Test
    public void legacySourceIsLeftUntouched() {
        String text = "class Foo { int count; }\n";
        HLnbParser.PreparedSource prepared = HLnbParser.prepareSource(text, null);
        assertFalse(prepared.v1);
        assertEquals(text, prepared.compiledText);
    }

    @Test
    public void parserResultMapsOffsetsBothWays() {
        String original = "def package demo;\n";
        HLnbParser.PreparedSource prepared = HLnbParser.prepareSource(original, null);
        HLnbParserResult result = new HLnbParserResult(null, null, null, null, null, original,
                prepared.mapping, true);
        assertTrue(result.isV1());
        assertEquals(result.toOriginalOffset(result.toCompiledOffset(4)), 4);
    }
}
