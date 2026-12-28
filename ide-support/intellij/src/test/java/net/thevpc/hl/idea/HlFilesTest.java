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
}
