package net.hl.ide.hl4nb.run;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HLnbRunSupportTest {

    @TempDir
    Path tempDir;

    @Test
    public void fileWithMainIsExecutable() {
        assertTrue(HLnbRunSupport.isExecutable("""
                fun main(String[] args) {
                    println("Hi");
                }
                """));
    }

    @Test
    public void standardDialectMainInModuleIsExecutable() {
        assertTrue(HLnbRunSupport.isExecutable("""
                def package com.example.demo;

                fun Void main(String[] args) {
                    println("Hi");
                }
                """, true));
    }

    @Test
    public void fileWithTopLevelStatementsIsExecutable() {
        assertTrue(HLnbRunSupport.isExecutable("""
                println("top level");
                int x = 4;
                println(x);
                """));
    }

    @Test
    public void fileWithGlobalFieldInitializerIsExecutable() {
        assertTrue(HLnbRunSupport.isExecutable("""
                int x = 4;
                """));
    }

    @Test
    public void declarationsWithoutMainAreNotExecutable() {
        assertFalse(HLnbRunSupport.isExecutable("""
                type A() {
                }
                """, true));
    }

    @Test
    public void emptyAndPackageOnlyFilesAreNotExecutable() {
        assertFalse(HLnbRunSupport.isExecutable(""));
        assertFalse(HLnbRunSupport.isExecutable("def package com.example.demo;\n"));
    }

    @Test
    public void findsNearestModuleDescriptor() throws Exception {
        Path module = tempDir.resolve("module.hl");
        Path main = tempDir.resolve("src/main/hl/com/example/demo/Main.hl");
        Files.createDirectories(main.getParent());
        Files.writeString(module, "def module \"com.example:demo#1.0\" {\n}\n");
        Files.writeString(main, "def package com.example.demo;\nfun Void main(String[] args) {}\n");
        assertEquals(module.toAbsolutePath().normalize(),
                HLnbRunSupport.findModuleDescriptor(main).toAbsolutePath().normalize());
        assertTrue(HLnbRunSupport.isExecutable(Files.readString(main),
                HLnbRunSupport.findModuleDescriptor(main) != null));
    }
}
