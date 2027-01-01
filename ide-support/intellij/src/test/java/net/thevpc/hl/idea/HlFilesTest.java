package net.thevpc.hl.idea;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HlFilesTest {

    @Test
    public void recognizesHadraFiles() {
        assertTrue(HlFiles.isSupportedFileName("main.hl"));
        assertTrue(HlFiles.isSupportedFileName("MAIN.HL"));
        assertFalse(HlFiles.isSupportedFileName("Main.java"));
        assertEquals("hl", HlFiles.languageIdForFileName("main.hl"));
        assertEquals("plaintext", HlFiles.languageIdForFileName("Main.java"));
    }

    @Test
    public void pluginDescriptorRegistersHlFileTypeAndLspProvider() throws Exception {
        String descriptor = "/META-INF/plugin.xml";
        try (java.io.InputStream in = HlFilesTest.class.getResourceAsStream(descriptor)) {
            org.junit.jupiter.api.Assertions.assertNotNull(in, "plugin.xml missing");
            String xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(xml.contains("extensions=\"hl\""));
            assertTrue(xml.contains("HlLspServerSupportProvider"));
        }
    }

    @Test
    public void nutsLaunchCommandTargetsHadraServer() throws Exception {
        System.setProperty("hadra.nuts", "/bin/sh");
        try {
            java.util.List<String> command = HlNutsLocator.buildServerCommand();
            assertEquals("/bin/sh", command.get(0));
            assertTrue(command.contains(HlNutsLocator.SERVER_ID));
            assertTrue(command.contains("--stdio"));
        } finally {
            System.clearProperty("hadra.nuts");
        }
    }

    @Test
    public void semanticTokenSupportCoversTheServerLegend() {
        HlSemanticTokensSupport support = new HlSemanticTokensSupport();
        java.util.List<String> types = support.getTokenTypes();
        for (String type : new String[]{"namespace", "type", "class", "enum", "interface", "struct",
                "typeParameter", "parameter", "variable", "property", "enumMember", "event", "function",
                "method", "macro", "keyword", "modifier", "comment", "string", "number", "regexp",
                "operator", "decorator", "annotation", "separator", "boolean", "null", "heading",
                "link", "emphasis", "strong", "markup", "tag", "attribute"}) {
            assertTrue(types.contains(type), type + " is a server semantic token type: " + types);
        }
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.CONSTANT,
                support.getTextAttributesKey("boolean", java.util.List.of()));
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.OPERATION_SIGN,
                support.getTextAttributesKey("separator", java.util.List.of()));
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.METADATA,
                support.getTextAttributesKey("decorator", java.util.List.of()));
        assertEquals(com.intellij.openapi.editor.DefaultLanguageHighlighterColors.METADATA,
                support.getTextAttributesKey("annotation", java.util.List.of()));
    }

    @Test
    public void fileTypeKeywordsAreTheOnesOfStandardDialectV1() throws Exception {
        String xml = java.nio.file.Files.readString(java.nio.file.Path.of("filetypes", "Hadra Lang Script.xml"));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<keywords keywords=\"([^\"]*)\"").matcher(xml);
        assertTrue(m.find(), xml);
        java.util.List<String> keywords = java.util.Arrays.asList(m.group(1).split(";"));
        for (String k : new String[]{"fun", "var", "type", "def", "yield"}) {
            assertTrue(keywords.contains(k), k + " is a keyword: " + keywords);
        }
        for (String k : new String[]{"class", "val", "extends"}) {
            assertFalse(keywords.contains(k), k + " is not syntax any more: " + keywords);
        }
    }
}
