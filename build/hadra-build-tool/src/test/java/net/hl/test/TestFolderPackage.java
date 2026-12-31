package net.hl.test;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import net.hl.compiler.utils.HSharedUtils;
import net.hl.compiler.utils.SetLog;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/** A file with no `def package` and no qualified type name takes the package of its folder under the source root. */
public class TestFolderPackage {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @Test
    public void packageOfFolder() {
        Assertions.assertEquals("com.example.app", HSharedUtils.packageOfFolder("/p/src/main/hl/com/example/app/Main.hl"));
        Assertions.assertEquals("a", HSharedUtils.packageOfFolder("C:\\p\\src\\test\\hl\\a\\X.hl"));
        Assertions.assertNull(HSharedUtils.packageOfFolder("/p/src/main/hl/Main.hl"));
        Assertions.assertNull(HSharedUtils.packageOfFolder("/p/other/Main.hl"));
        Assertions.assertNull(HSharedUtils.packageOfFolder("<user-text-0>"));
    }

    private static HProject compile(Path java, String module, String pkgDir, String... files) throws Exception {
        Path root = Files.createTempDirectory("hl-pkg-");
        Path dir = root.resolve("src/main/hl").resolve(pkgDir);
        Files.createDirectories(dir);
        Files.writeString(root.resolve("module.hl"), module);
        SetLog.prepare();
        HL hl = HL.create();
        hl.addSourceFile(root.resolve("module.hl").toString());
        for (int i = 0; i < files.length; i += 2) {
            Files.writeString(dir.resolve(files[i]), files[i + 1]);
            hl.addSourceFile(dir.resolve(files[i]).toString());
        }
        return hl.setJavaFolder(java.toString()).addTask(HTask.JAVA).addTask(HTask.COMPILE).compile();
    }

    @Test
    public void typesTakeTheFolderPackageAndTopLevelCodeSeesThem() throws Exception {
        Path java = Files.createTempDirectory("hl-pkg-java-");
        HProject p = compile(java, "def module \"com.example:app#1.0.0\" {\n}\n", "com/example/Core",
                "Complex.hl", "type Complex(Double r, Double i) {}\n",
                "Main.hl", "fun Void main(String[] args) {\n    Complex c = Complex(1, 2);\n    println(c.r);\n}\n");
        Assertions.assertTrue(p.isSuccessful());
        // the package is kept as written: not lowercased
        Path complex = java.resolve("com/example/Core/Complex.java");
        Assertions.assertTrue(Files.isRegularFile(complex), "generated: " + java);
        Assertions.assertTrue(Files.readString(complex).contains("package com.example.Core;"));
    }

    @Test
    public void aPackageNamedLikeTheModuleClassIsRefused() throws Exception {
        Path java = Files.createTempDirectory("hl-pkg-java-");
        HProject p = compile(java, "def module \"com.example:Same#1.0.0\" {\n}\n", "com/example/Same",
                "Complex.hl", "type Complex(Double r, Double i) {}\n");
        Assertions.assertFalse(p.isSuccessful());
    }

    @Test
    public void anExtensionWorksOnAQualifiedTypeName() throws Exception {
        Path java = Files.createTempDirectory("hl-pkg-java-");
        HProject p = compile(java, "def module \"com.example:app#1.0.0\" {\n}\n", "com/example/core",
                "Complex.hl", "@data type com.example.core.Complex(Double r, Double i) {}\n",
                "Main.hl", "fun Void main(String[] args) {\n    Complex c(1, 2);\n    println(c);\n}\n");
        Assertions.assertTrue(p.isSuccessful());
        String generated = Files.readString(java.resolve("com/example/core/Complex.java"));
        Assertions.assertTrue(generated.contains("\"Complex(\"") && generated.contains("\"r=\""), generated);
    }
}
