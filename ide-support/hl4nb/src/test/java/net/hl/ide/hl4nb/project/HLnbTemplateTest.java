package net.hl.ide.hl4nb.project;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.hl.compiler.core.HadraLanguage;
import net.hl.compiler.lsp.HLSPCompiler;
import net.hl.compiler.module.HModuleBlock;
import net.thevpc.nuts.Nuts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbTemplateTest {

    @BeforeAll
    static void initNuts() {
        Nuts.require("--offline", "--skip-welcome", "--!progress", "--color=never", "--yes",
                "--!init-platforms", "--!init-scripts", "--!init-launchers", "--!switch",
                "--desktop-launcher=unsupported", "--menu-launcher=unsupported", "--user-launcher=unsupported");
    }

    @Test
    public void projectTemplateUsesStandardDialectV1Layout() throws Exception {
        String resource = "/net/hl/ide/hl4nb/project/templates/script/HadraLangScriptProjectProject.zip";
        try (InputStream in = HLnbTemplateTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "template resource missing");
            try (ZipInputStream zip = new ZipInputStream(in)) {
                ZipEntry entry;
                boolean foundPom = false;
                boolean foundModule = false;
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
                        assertTrue(text.contains("<goal>hl-test</goal>"), "the tests under src/test/hl are generated too");
                        assertFalse(text.contains("hadra-lang-stdlib"));
                    } else if ("module.hl".equals(entry.getName())) {
                        foundModule = true;
                        assertTrue(text.startsWith("def module \"__GROUP_ID__:__ARTIFACT_ID__#__VERSION__\""), text);
                        assertFalse(text.contains("package __GROUP_ID__:"));
                        String moduleText = text
                                .replace("__GROUP_ID__", "com.example")
                                .replace("__ARTIFACT_ID__", "demo")
                                .replace("__VERSION__", "1.0.0");
                        HModuleBlock block = HModuleBlock.parseHeader(moduleText);
                        assertNotNull(block, "module template must be a valid v1 module header");
                    } else if ("src/main/hl/Main.hl".equals(entry.getName())) {
                        foundMain = true;
                        assertTrue(text.contains("def package __PACKAGE_NAME__;"), text);

                        assertTrue(text.contains("fun Void main(String[] args)"), text);
                        assertFalse(text.contains("fun void"), text);
                        assertFalse(text.startsWith("package com.example:"), text);
                        String generated = text.replace("__PACKAGE_NAME__", "com.example.demo");
                        assertNoDiagnostics("com/example/demo/Main.hl", generated);
                    }
                }
                assertTrue(foundPom);
                assertTrue(foundModule);
                assertTrue(foundMain);
                assertTrue(entries <= 10, "template should not contain old IDE/project junk: " + entries);
            }
        }
    }

    @Test
    public void fileTemplatesUseFreemarkerAndStandardDialectV1Syntax() throws Exception {
        try (InputStream in = HLnbTemplateTest.class.getResourceAsStream("/net/hl/ide/hl4nb/layer.xml")) {
            assertNotNull(in, "layer.xml missing");
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(3, xml.split("javax.script.ScriptEngine", -1).length - 1, xml);
            assertTrue(xml.contains("stringvalue=\"freemarker\""), xml);
            assertEquals(3, xml.split("HLNewFileWizardIterator", -1).length - 1, xml);
            assertEquals(3, xml.split("requireProject", -1).length - 1, xml);
            for (String name : new String[]{"HLNewClass.hl", "HLNewScript.hl", "HLNewFile.hl"}) {
                try (InputStream templateIn = HLnbTemplateTest.class.getResourceAsStream(
                        "/net/hl/ide/hl4nb/" + name)) {
                    assertNotNull(templateIn, name + " missing");
                    String text = new String(templateIn.readAllBytes(), StandardCharsets.UTF_8);
                    assertTrue(text.contains("def package ${package};"), name + ": " + text);
                    assertTrue(text.contains("package?? && package != \"\""), name + ": " + text);
                    if (name.equals("HLNewClass.hl")) {
                        assertTrue(text.contains("type ${name}()"), name + ": " + text);
                        assertFalse(text.contains("type class"), name + ": " + text);
                        assertFalse(text.contains("\nclass ${name}"), name + ": " + text);
                        assertNoDiagnostics("com/example/demo/Demo.hl",
                                "def package com.example.demo;\n\ntype Demo() {\n\n}\n");
                    } else if (name.equals("HLNewScript.hl")) {
                        assertTrue(text.contains("fun Void main(String[] args)"), name + ": " + text);
                        assertFalse(text.contains("fun void"), name + ": " + text);
                        assertNoDiagnostics("com/example/demo/Main.hl",
                                "def package com.example.demo;\n\nfun Void main(String[] args) {\n"
                                        + "    println(\"Hello world\");\n}\n");
                    }
                }
            }
        }
    }

    private static void assertNoDiagnostics(String name, String text) {
        HLSPCompiler.Snapshot snapshot = HLSPCompiler.compile(
                HadraLanguage.getSingleton(),
                List.of(new HLSPCompiler.Source(name, text)),
                "template-test", true);
        List<HLSPCompiler.Diagnostic> diagnostics = snapshot.diagnosticsFor(name);
        assertTrue(diagnostics.isEmpty(), name + " diagnostics: "
                + diagnostics.stream().map(d -> d.code + ": " + d.message).toList());
    }

    @Test
    public void canonicalSourceRootsMatchMavenPlugin() {
        assertEquals("src/main/hl", HLSourcesImpl.MAIN_ROOT);
        assertEquals("src/test/hl", HLSourcesImpl.TEST_ROOT);
        assertEquals("hl", new HLRootProvider().kind());
    }
}
