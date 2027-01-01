package net.hl.ide.hl4nb;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.hl.ide.hl4nb.refactor.HLnbRefactorRequest;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.WorkspaceSymbolInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbWorkspaceFeaturesTest {

    @TempDir
    Path dir;

    @Test
    public void searchesWorkspaceSymbolsFromProjectRoots() throws Exception {
        Files.writeString(dir.resolve("module.hl"), "def module \"com.ex:demo#1.0\" {\n}\n");
        Path source = dir.resolve("src/main/hl/com/ex/Foo.hl");
        Files.createDirectories(source.getParent());
        Files.writeString(source, """
                def package com.ex;

                type Foo(Int count) {
                    fun Int get() -> count;
                }
                """);
        List<WorkspaceSymbolInfo> symbols = HLnbSymbolSearch.search("Foo", List.of(dir));
        assertTrue(symbols.stream().anyMatch(s -> s.name().equals("Foo") && s.kind() == SymbolKind.CLASS),
                symbols.toString());
        List<WorkspaceSymbolInfo> methods = HLnbSymbolSearch.search("get", List.of(dir));
        assertTrue(methods.stream().anyMatch(s -> s.name().equals("get") && "Foo".equals(s.containerName())),
                methods.toString());
    }

    @Test
    public void validatesAndNormalizesRefactorNames() throws Exception {
        Path file = dir.resolve("src/main/hl/com/ex/Foo.hl");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "def package com.ex;\ntype Foo();\n");
        org.openide.filesystems.FileObject fo = org.openide.filesystems.FileUtil.toFileObject(file.toFile());
        assertNotNull(fo);
        HLnbRefactorRequest symbol = new HLnbRefactorRequest(HLnbRefactorRequest.Kind.SYMBOL, fo, 0, "Foo");
        assertNull(HLnbRefactorRequest.validateNewName(symbol, "Bar"));
        assertNotNull(HLnbRefactorRequest.validateNewName(symbol, "class"));
        assertNotNull(HLnbRefactorRequest.validateNewName(symbol, "Bad Name"));
        HLnbRefactorRequest fileRequest = new HLnbRefactorRequest(HLnbRefactorRequest.Kind.FILE, fo, 0, "Foo");
        assertEquals("Bar", HLnbRefactorRequest.normalizeName(fileRequest, "Bar.hl"));
        assertNull(HLnbRefactorRequest.validateNewName(fileRequest, "Bar"));
        assertNotNull(HLnbRefactorRequest.validateNewName(fileRequest, "../Bar"));
    }

    @Test
    public void resolvesGoToDefinitionThroughTheSharedModel() throws Exception {
        Path source = dir.resolve("src/main/hl/com/ex/Use.hl");
        Files.createDirectories(source.getParent());
        String text = "@dialect prelude;\ntype Foo() {}\nfun Foo make() -> Foo();\n";
        Files.writeString(source, text);
        org.openide.filesystems.FileObject fo = org.openide.filesystems.FileUtil.toFileObject(source.toFile());
        assertNotNull(fo);
        int offset = text.indexOf("Foo make") + 1;
        net.hl.lsp.api.Location location = HLnbGoToSupport.resolve(fo, offset, HLnbGoToSupport.Mode.DEFINITION);
        assertNotNull(location, "definition of Foo");
        assertTrue(location.uri().endsWith("/src/main/hl/com/ex/Use.hl"), location.uri());
        assertEquals(1, location.range().start().line());
    }

    @Test
    public void layerExposesRefactorSearchAndNavigationActions() throws Exception {
        try (java.io.InputStream in = getClass().getResourceAsStream("/net/hl/ide/hl4nb/layer.xml")) {
            assertNotNull(in, "layer.xml missing");
            String xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(xml.contains("GoToType.shadow"), xml);
            assertTrue(xml.contains("GoToSymbol.shadow"), xml);
            assertTrue(xml.contains("RenameAction.shadow"), xml);
            assertTrue(xml.contains("WhereUsedAction.shadow"), xml);
            assertTrue(xml.contains("netbeans-modules-jumpto-symbol-GoToSymbol"), xml);
            assertTrue(xml.contains("Loaders"), xml);
        }
    }

    @Test
    public void serviceRegistrationsAreGenerated() throws Exception {
        for (String service : new String[]{
                "META-INF/services/org.netbeans.modules.refactoring.spi.ui.ActionsImplementationProvider",
                "META-INF/services/org.netbeans.modules.refactoring.spi.RefactoringPluginFactory",
                "META-INF/services/org.netbeans.spi.jumpto.symbol.SymbolProvider",
                "META-INF/services/org.netbeans.spi.jumpto.type.TypeProvider"}) {
            try (java.io.InputStream in = getClass().getClassLoader().getResourceAsStream(service)) {
                assertNotNull(in, service);
                String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                assertTrue(text.contains("net.hl.ide.hl4nb"), service + ": " + text);
            }
        }
    }
}
