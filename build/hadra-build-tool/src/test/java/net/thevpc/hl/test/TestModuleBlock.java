package net.thevpc.hl.test;

import net.hl.compiler.module.HModuleBlock;
import net.hl.compiler.module.HModulePom;
import net.hl.compiler.parser.HDialectV1;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** the `def module` header (HL-GRAMMAR §2.3, HL-MODULES-DESIGN): parsing every section, the pom `hl sync-maven` writes, the header the backend reads */
public class TestModuleBlock {
    private static final String FULL = "def module \"com.example:shop-core#1.0\" {\n"
            + "    deps {\n"
            + "        \"org.example:util#2.0\"\n"
            + "        \"org.example:lib#3.1\" for runtime\n"
            + "        \"org.example:tool#1.0\" for optional\n"
            + "        \"org.example:big#4.0\" without \"commons-logging:commons-logging\"\n"
            + "        \"org.junit.jupiter:junit-jupiter#5.10.2\" for test;\n"
            + "        \"org.example:platform#5?packaging=pom\";\n"
            + "        \"io.netty:netty-transport-native-epoll:linux-x86_64#4.1.110\";\n"
            + "    }\n"
            + "    props { java.release = \"25\"  app.name ?= \"shop\" }\n"
            + "    versions { \"org.springframework.boot:spring-boot-dependencies#3.3.0\"  \"org.slf4j:slf4j-api\" = \"2.0.13\" }\n"
            + "    repositories { @id(\"central2\") \"https://repo.example.com/maven\"  !\"https://old.example.com\" }\n"
            + "    info { description = \"Core of the shop\"  license = \"Apache-2.0\"  url = \"https://example.com/shop\" }\n"
            + "    maven {\n"
            + "        \"\"\"\n"
            + "        <licenses>\n"
            + "          <license><name>Apache-2.0</name></license>\n"
            + "        </licenses>\n"
            + "        <build>\n"
            + "          <plugins>\n"
            + "            <plugin><artifactId>maven-source-plugin</artifactId></plugin>\n"
            + "          </plugins>\n"
            + "        </build>\n"
            + "        \"\"\"\n"
            + "    }\n"
            + "}\n"
            + "def package com.example.shop;\n";

    @Test
    public void everySectionIsRead() {
        HModuleBlock b = HModuleBlock.parseHeader(FULL);
        Assertions.assertEquals("com.example", b.identity.group);
        Assertions.assertEquals("shop-core", b.identity.artifact);
        Assertions.assertEquals("1.0", b.identity.version);
        Assertions.assertEquals(7, b.deps.size());
        Assertions.assertEquals("runtime", b.deps.get(1).scope);
        Assertions.assertTrue(b.deps.get(2).optional);
        Assertions.assertEquals("commons-logging:commons-logging", b.deps.get(3).without.get(0));
        Assertions.assertEquals("test", b.deps.get(4).scope);
        Assertions.assertEquals("pom", b.deps.get(5).coordinate.packaging);
        Assertions.assertEquals("linux-x86_64", b.deps.get(6).coordinate.classifier);
        Assertions.assertEquals("25", b.props.get("java.release"));
        Assertions.assertTrue(b.defaultProps.contains("app.name"));
        Assertions.assertEquals(2, b.versions.size());
        Assertions.assertNull(b.versions.get(0).value);
        Assertions.assertEquals("2.0.13", b.versions.get(1).value);
        Assertions.assertEquals("central2", b.repositories.get(0).annotations.get("id"));
        Assertions.assertTrue(b.repositories.get(1).excluded);
        Assertions.assertEquals("Apache-2.0", b.info.get("license"));
        Assertions.assertTrue(b.maven.contains("maven-source-plugin"));
    }

    @Test
    public void theMavenPomIsGeneratedFromTheBlock() {
        String pom = HModulePom.generate(HModuleBlock.parseHeader(FULL), "shop.hl");
        Assertions.assertTrue(pom.contains("<groupId>com.example</groupId>"), pom);
        Assertions.assertTrue(pom.contains("<artifactId>shop-core</artifactId>"), pom);
        Assertions.assertTrue(pom.contains("<scope>test</scope>"), pom);
        Assertions.assertTrue(pom.contains("<scope>runtime</scope>"), pom);
        Assertions.assertTrue(pom.contains("<optional>true</optional>"), pom);
        Assertions.assertTrue(pom.contains("<exclusion><groupId>commons-logging</groupId><artifactId>commons-logging</artifactId></exclusion>"), pom);
        Assertions.assertTrue(pom.contains("<type>pom</type>"), pom);
        Assertions.assertTrue(pom.contains("<classifier>linux-x86_64</classifier>"), pom);
        Assertions.assertTrue(pom.contains("<scope>import</scope>"), pom);
        Assertions.assertTrue(pom.contains("<java.release>25</java.release>"), pom);
        Assertions.assertTrue(pom.contains("<id>central2</id>"), pom);
        Assertions.assertFalse(pom.contains("old.example.com"), pom);
        Assertions.assertTrue(pom.contains("<description>Core of the shop</description>"), pom);
        Assertions.assertTrue(pom.contains("hadra-maven-plugin"), pom);
        // the raw fragment: its plugin joins the generated list, its licenses are appended
        Assertions.assertTrue(pom.indexOf("maven-source-plugin") > pom.indexOf("hadra-maven-plugin"), pom);
        Assertions.assertTrue(pom.contains("<license><name>Apache-2.0</name></license>"), pom);
        Assertions.assertTrue(pom.contains("generated by `hl sync-maven`"), pom);
    }

    @Test
    public void publishRepositoriesBecomeDistributionManagement() {
        String m = "def module \"com.example:shop#1.0\" {\n"
                + "  repositories {\n"
                + "    @id(\"release-repo\") @publish @releases(true) @snapshots(false) \"https://repo.example/releases\"\n"
                + "    @id(\"snap-repo\") @publish @releases(false) @snapshots(true) \"https://repo.example/snapshots\"\n"
                + "    @id(\"readonly\") \"https://repo.example/read\"\n"
                + "  }\n}\n";
        String pom = HModulePom.generate(HModuleBlock.parseHeader(m), "module.hl");
        Assertions.assertTrue(pom.contains("<distributionManagement>"), pom);
        Assertions.assertTrue(pom.contains("<repository>\n      <id>release-repo</id>\n      <url>https://repo.example/releases</url>"), pom);
        Assertions.assertTrue(pom.contains("<snapshotRepository>\n      <id>snap-repo</id>\n      <url>https://repo.example/snapshots</url>"), pom);
        Assertions.assertFalse(pom.contains("<id>readonly</id></distributionManagement>"), pom);
        Assertions.assertTrue(pom.contains("<artifactId>maven-source-plugin</artifactId>"), pom);
        Assertions.assertTrue(pom.contains("<artifactId>maven-javadoc-plugin</artifactId>"), pom);
        Assertions.assertTrue(pom.contains("<artifactId>maven-gpg-plugin</artifactId>") && pom.contains("<gpg.skip>true</gpg.skip>"), pom);
    }

    @Test
    public void aWorkspaceModuleListsItsModules() {
        HModuleBlock b = HModuleBlock.parseHeader("def module \"com.example:shop#1.0\" { modules { \"core\" \"web\" !\"scratch\" } }");
        String pom = HModulePom.generate(b, "module.hl");
        Assertions.assertTrue(pom.contains("<packaging>pom</packaging>"), pom);
        Assertions.assertTrue(pom.contains("<module>core</module>") && pom.contains("<module>web</module>"), pom);
        Assertions.assertFalse(pom.contains("scratch"), pom);
    }

    @Test
    public void invalidCoordinatesAndSectionsAreRefused() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> HModuleBlock.parseHeader("def module \"a:b#1\" { deps { \"x:y#1?os=linux\" } }"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> HModuleBlock.parseHeader("def module \"a:b#1\" { deps { \"x:y#1?packaging=war\" } }"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> HModuleBlock.parseHeader("def module \"a:b#1\" { deps { } deps { } }"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> HModuleBlock.parseHeader("def module \"nonsense\" { }"));
    }

    @Test
    public void theBackendHeaderCarriesThePackageAndTheDependencies() {
        String in = "def module \"com.example:shop#1.0\" {\n deps { \"org.example:util#2.0\"; \"org.junit.jupiter:junit-jupiter#5.10.2\" for test; }\n}\ndef package com.example.shop;\nprintln(1);\n";
        String out = HDialectV1.rewrite(in);
        Assertions.assertTrue(out.contains("package com.example.shop:shop#1.0 {"), out);
        Assertions.assertTrue(out.contains("import package org.example:util#2.0;"), out);
        Assertions.assertTrue(out.contains("import package org.junit.jupiter:junit-jupiter#5.10.2 for test;"), out);
        Assertions.assertEquals(in.split("\n", -1).length, out.split("\n", -1).length, "the lines of the file do not move");
    }

    @Test
    public void shopkitsModuleBlockIsValid() throws IOException {
        String text = new String(Files.readAllBytes(Paths.get("../../doc/examples/shopkit/shopkit.hl")), StandardCharsets.UTF_8);
        HModuleBlock b = HModuleBlock.parseHeader(text);
        Assertions.assertEquals("org.example:shopkit#1.0", b.identity.toString());
        Assertions.assertEquals(2, b.deps.size());
        Assertions.assertEquals("test", b.deps.get(1).scope);
        Assertions.assertTrue(HModulePom.generate(b, "shopkit.hl").contains("<artifactId>shopkit</artifactId>"));
    }

    @Test
    public void propsExpandInDependencyVersions() {
        HModuleBlock b = HModuleBlock.parseHeader("def module \"g:a#1.0\" { deps { \"x:y#${v}\"; \"x:z#${project.version}\" } props { v = \"2.5\" } }");
        Assertions.assertEquals("x:y#2.5", b.resolved(b.deps.get(0)).coordinate.toString());
        Assertions.assertEquals("x:z#1.0", b.resolved(b.deps.get(1)).coordinate.toString());
        HModuleBlock missing = HModuleBlock.parseHeader("def module \"g:a#1.0\" { deps { \"x:y#${nope}\" } }");
        IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class, () -> missing.resolved(missing.deps.get(0)));
        Assertions.assertTrue(e.getMessage().contains("HL-E-PROP"), e.getMessage());
    }

    @Test
    public void blocksOfOneProjectMergeAndConflictsAreErrors() {
        java.util.List<String> files = java.util.Arrays.asList("a.hl", "b.hl");
        HModuleBlock a = HModuleBlock.parseHeader("def module \"g:m#1\" { deps { \"x:y#1.0\"; \"x:t#2.0\" for test } }");
        HModuleBlock same = HModuleBlock.parseHeader("def module \"g:m#1\" { deps { \"x:y#1.0\"; \"x:t#2.0\"; \"x:w#3\" } }");
        java.util.List<HModuleBlock.Merged> merged = HModuleBlock.merge(files, java.util.Arrays.asList(a, same));
        Assertions.assertEquals(3, merged.size());
        Assertions.assertEquals("compile", merged.get(1).dep.scope, "the widest scope wins");
        Assertions.assertEquals("b.hl", merged.get(2).file);
        HModuleBlock other = HModuleBlock.parseHeader("def module \"g:m#1\" { deps { \"x:y#9.9\" } }");
        IllegalStateException conflict = Assertions.assertThrows(IllegalStateException.class,
                () -> HModuleBlock.merge(files, java.util.Arrays.asList(a, other)));
        Assertions.assertTrue(conflict.getMessage().contains("HL-E-DEP-CONFLICT") && conflict.getMessage().contains("a.hl") && conflict.getMessage().contains("b.hl"), conflict.getMessage());
        HModuleBlock elsewhere = HModuleBlock.parseHeader("def module \"g:other#1\" { }");
        IllegalStateException identity = Assertions.assertThrows(IllegalStateException.class,
                () -> HModuleBlock.merge(files, java.util.Arrays.asList(a, elsewhere)));
        Assertions.assertTrue(identity.getMessage().contains("HL-E-MODULE-IDENTITY"), identity.getMessage());
    }

    @Test
    public void theBackendHeaderCarriesTheMergedDependencies() {
        java.util.List<String> raw = java.util.Arrays.asList(
                "def module \"g:m#1\" { deps { \"x:y#1.0\" } }\ndef package a.b;\n",
                "def module \"g:m#1\" { deps { \"x:w#${w}\" } props { w = \"3\" } }\ndef package a.b;\n");
        String before = System.getProperty("hl.skipDeps");
        System.clearProperty("hl.skipDeps");
        HDialectV1.beginProject(raw);
        try {
            String first = HDialectV1.rewriteWithMap(raw.get(0), true).text;
            Assertions.assertTrue(first.contains("import package x:y#1.0") && first.contains("import package x:w#3"), first);
        } finally {
            HDialectV1.endProject();
            if (before != null) {
                System.setProperty("hl.skipDeps", before);
            }
        }
    }
}
