package net.hl.ide.hl4nb.project;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.hl.compiler.core.HadraLanguage;
import net.hl.ide.hl4nb.editor.parser.HLnbSilentCompilerLog;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.source.JTextSourceFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbTemplateTest {

    @Test
    public void projectTemplateIsSmallAndUsesCurrentCoordinates() throws Exception {
        String resource = "/net/hl/ide/hl4nb/project/templates/script/HadraLangScriptProjectProject.zip";
        try (InputStream in = HLnbTemplateTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "template resource missing");
            try (ZipInputStream zip = new ZipInputStream(in)) {
                ZipEntry entry;
                boolean foundPom = false;
                boolean foundMain = false;
                int entries = 0;
                while ((entry = zip.getNextEntry()) != null) {
                    entries++;
                    if (entry.isDirectory()) {
                        continue;
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int n;
                    while ((n = zip.read(buffer)) >= 0) {
                        if (n > 0) {
                            out.write(buffer, 0, n);
                        }
                    }
                    String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
                    if ("pom.xml".equals(entry.getName())) {
                        foundPom = true;
                        assertTrue(text.contains("__GROUP_ID__"));
                        assertTrue(text.contains("__ARTIFACT_ID__"));
                        assertTrue(text.contains("__VERSION__"));
                        assertTrue(text.contains("<artifactId>hadra-maven-plugin</artifactId>"));
                        assertTrue(text.contains("<goal>hl</goal>"));
                        assertFalse(text.contains("hadra-lang-stdlib"));
                    } else if ("src/main/hl/Main.hl".equals(entry.getName())) {
                        foundMain = true;
                        assertTrue(text.contains("fun void main"));
                        assertFalse(text.startsWith("package "));
                        String generated = "package com.example:demo#1.0;\n\n" + text;
                        JContext context = HadraLanguage.getSingleton().newContext();
                        HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
                        context.log(log);
                        new DefaultJCompilationUnit(
                                JTextSourceFactory.fromString(generated, "Main.hl"), context);
                        assertEquals(0, log.getErrorCount(), "template Main.hl must parse cleanly");
                    }
                }
                assertTrue(foundPom);
                assertTrue(foundMain);
                assertTrue(entries <= 8, "template should not contain old IDE/project junk: " + entries);
            }
        }
    }

    @Test
    public void canonicalSourceRootsMatchMavenPlugin() {
        assertEquals("src/main/hl", HLSourcesImpl.MAIN_ROOT);
        assertEquals("src/test/hl", HLSourcesImpl.TEST_ROOT);
        assertEquals("hl", new HLRootProvider().kind());
    }
}
