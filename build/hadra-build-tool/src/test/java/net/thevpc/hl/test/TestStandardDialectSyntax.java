package net.thevpc.hl.test;

import net.hl.compiler.module.HModuleBlock;
import net.hl.compiler.parser.HDialectV1;
import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The surface of Standard Dialect v1 of 2026-12-28 (HL-SPEC D13 to D15): `type X` is the only type declaration, kinds are annotations, `package`
 * is `def package`, dependencies are `def deps`, syntax is `def syntax`; and what the example projects use besides (a default implementation
 * for an interface type, `yield` in a switch expression).
 */
public class TestStandardDialectSyntax {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static String norm(String text) {
        return HDialectV1.normalize(text, true).text;
    }

    private static void run(String source, String expectedStdout) {
        RunHelper.Result r = RunHelper.run(source);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(expectedStdout, r.stdout, r.toString());
    }

    // ------------------------------------------------------------------------------------------------------------ the normal form

    @Test
    public void aPlainTypeIsAClass() {
        Assertions.assertEquals("type class User(String name);", norm("type User(String name);"));
        Assertions.assertEquals("@value type class Money(Long cents);", norm("@value type Money(Long cents);"));
    }

    @Test
    public void kindsAreAnnotations() {
        Assertions.assertEquals("type enum Color { RED }", norm("@enum type Color { RED }").trim().replaceAll("\\s+", " "));
        Assertions.assertTrue(norm("@interface type Shape { }").trim().startsWith("type interface Shape"));
        Assertions.assertTrue(norm("@open @enum type OrderStatus(String l) { A(\"a\") }").contains("type enum OrderStatus"));
        Assertions.assertTrue(norm("@record type P(Int x, Int y);").contains("@value type class P"));
    }

    @Test
    public void anAliasUsesEquals() {
        Assertions.assertTrue(norm("type Id = Int;").contains("type alias Id = Int;"));
        // the annotations of an alias go with it: it has no class
        Assertions.assertFalse(norm("@private type Id = Int;").contains("@private"));
    }

    @Test
    public void defPackageIsThePackageStatement() {
        Assertions.assertTrue(norm("def package a.b;\ntype X();").trim().startsWith("package a.b;"));
    }

    @Test
    public void typeIsAnOrdinaryNameWhereItIsNotADeclaration() {
        String s = "var String type = \"t\";\nx.type = 3;\nfoo(type = 1);\nfun void f(String type, Int n) { type = type + n; }";
        Assertions.assertEquals(s, norm(s));
    }

    @Test
    public void theOldSpellingsAreRefused() {
        for (String[] c : new String[][]{
                {"type class A();", "type X"}, {"type interface I { }", "@interface type"}, {"type enum E { A }", "@enum type"},
                {"type alias A = Int;", "type X = T"}, {"package a.b;\ntype X();", "def package"}, {"@use syntax \"x\";", "def syntax"}}) {
            IllegalStateException ex = Assertions.assertThrows(IllegalStateException.class, () -> HDialectV1.normalize(c[0], true), c[0]);
            Assertions.assertTrue(ex.getMessage().startsWith("HL-E-OLD-SYNTAX"), ex.getMessage());
            Assertions.assertTrue(ex.getMessage().contains(c[1]), ex.getMessage());
        }
    }

    @Test
    public void aFileIsV1ByItsHeader() {
        Assertions.assertTrue(HDialectV1.isV1("def module \"g:a#1\" { }"));
        Assertions.assertTrue(HDialectV1.isV1("def deps \"g:a#1\";"));
        Assertions.assertTrue(HDialectV1.isV1("@auto def deps \"g:a#1\";"));
        Assertions.assertTrue(HDialectV1.isV1("def package a.b;"));
        Assertions.assertTrue(HDialectV1.isV1("// a comment\n@dialect prelude;"));
        Assertions.assertFalse(HDialectV1.isV1("package a.b;\nclass A { }"));
    }

    // ------------------------------------------------------------------------------------------------------------ the programs

    @Test
    public void classesEnumsInterfacesRun() {
        run("@dialect prelude;\n"
                + "@interface type Shape { fun Double area(); }\n"
                + "@enum type Unit(String label) { CM(\"cm\"), M(\"m\") }\n"
                + "type Square(Double side) : Shape { fun Double area() -> side * side; }\n"
                + "println(Square(3).area() + \" \" + Unit.M.label);\n", "9.0 m\n");
    }

    @Test
    public void aTypeAliasIsAnotherNameOfTheType() {
        run("@dialect prelude;\nimport java.util.*;\ntype Names = List<String>;\nvar Names n = List.of(\"a\", \"b\");\nprintln(n.size());\n", "2\n");
    }

    @Test
    public void defPackageDeclaresThePackage() {
        run("@dialect prelude;\ndef package demo.pkg;\ntype Box(Int v);\nprintln(Box(4).v);\n", "4\n");
    }

    @Test
    public void constructingAnInterfaceTypeBuildsItsDefaultImplementation() {
        run("@dialect prelude;\nimport java.util.*;\n"
                + "var Map<String, Int> m();\nm.put(\"a\", 1);\n"
                + "var List<Int> l();\nl.add(7);\n"
                + "var Set<String> s();\ns.add(\"x\");\ns.add(\"x\");\n"
                + "println(m.getClass().getSimpleName() + \" \" + l.getClass().getSimpleName() + \" \" + s.getClass().getSimpleName() + \" \" + s.size());\n",
                "HashMap ArrayList HashSet 1\n");
    }

    @Test
    public void yieldGivesTheValueOfASwitchArm() {
        run("@dialect prelude;\n@enum type K { A, B, C }\n"
                + "fun Double rate(K k) {\n    return switch (k) {\n        case A: yield 0.2;\n        case B: yield 0.0;\n        default: yield 0.1;\n    }\n}\n"
                + "fun String name(K k) {\n    return switch (k) {\n        case A -> { yield \"a\"; }\n        default -> { yield \"other\"; }\n    };\n}\n"
                + "println(rate(K.A) + \" \" + rate(K.B) + \" \" + rate(K.C) + \" \" + name(K.A) + \" \" + name(K.C));\n", "0.2 0.0 0.1 a other\n");
    }

    // ------------------------------------------------------------------------------------------------------------ the header constructs

    @Test
    public void defDepsIsAModuleFragment() {
        HModuleBlock one = HModuleBlock.parseHeader("def deps \"g:a#1.0\";\nprintln(1);");
        Assertions.assertNotNull(one);
        Assertions.assertNull(one.identity);
        Assertions.assertEquals(1, one.deps.size());
        Assertions.assertEquals("a", one.deps.get(0).coordinate.artifact);

        HModuleBlock more = HModuleBlock.parseHeader("def module \"g:m#1\" { }\n"
                + "def deps \"g:a#1.0\";\n"
                + "def deps { \"g:b#2.0\" for test; \"g:c#3\" }\n"
                + "@auto def deps \"g:d#4\" without \"x:y\";\n");
        Assertions.assertEquals("m", more.identity.artifact);
        Assertions.assertEquals(4, more.deps.size());
        Assertions.assertEquals("test", more.deps.get(1).scope);
        Assertions.assertEquals("x:y", more.deps.get(3).without.get(0));
        Assertions.assertTrue(more.autoDeps);
    }

    @Test
    public void defSyntaxAndDirectivesBetweenDepsAreNotPartOfTheBlock() {
        String text = "def deps \"g:a#1.0\";\ndef syntax \"query\";\n@nullsafety on;\ndef deps \"g:b#1.0\";\nprintln(1);";
        HModuleBlock b = HModuleBlock.parseHeader(text);
        Assertions.assertEquals(2, b.deps.size());
        Assertions.assertTrue(text.substring(b.end).trim().startsWith("println"));
    }

    @Test
    public void defDepsInAScriptRuns() {
        // the dependencies of a test are not fetched
        System.setProperty("hl.skipDeps", "true");
        try {
            run("def deps \"org.apache.commons:commons-lang3#3.14.0\";\n@dialect prelude;\nprintln(\"ok\");\n", "ok\n");
        } finally {
            System.clearProperty("hl.skipDeps");
        }
    }

    @Test
    public void defSyntaxActivatesAPack() {
        run("@dialect prelude;\ndef syntax query;\nimport java.util.*;\ntype P(String name, Int age);\n"
                + "var l = List.of(P(\"a\", 3), P(\"b\", 1));\n"
                + "println(from p in l orderby p.age select p.name);\n", "[b,a]\n");
    }

    @Test
    public void aPackageFileBringsItsImportsToWhoeverImportsThePackage() {
        RunHelper.Result r = RunHelper.runSources(
                "@dialect prelude;\ndef package lib;\ndef import java.util.concurrent.atomic.*;\n",                      // package.hl
                "@dialect prelude;\ndef package lib;\ntype Box(Int v);\n",
                "@dialect prelude;\ndef package app;\nimport lib.*;\nvar a = AtomicInteger(Box(3).v);\nprintln(a.incrementAndGet());\n");
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals("4\n", r.stdout, r.toString());
        // without the import of the package, `List` is not known
        RunHelper.Result without = RunHelper.runSources(
                "@dialect prelude;\ndef package lib;\ndef import java.util.concurrent.atomic.*;\n",
                "@dialect prelude;\ndef package lib;\ntype Box(Int v);\n",
                "@dialect prelude;\ndef package app;\nvar a = AtomicInteger(1);\n");
        Assertions.assertFalse(without.ok(), "the imports come with the package, not with the project");
    }

    @Test
    public void theEnvironmentLinesOfAModuleFile() {
        Assertions.assertEquals(java.util.Arrays.asList("def import lib.*;", "def syntax query;"),
                HDialectV1.environmentLines("def module \"g:a#1\" { }\ndef import lib.*;\n// def import ignored.*;\ndef syntax query;\ntype X();\n"));
    }
}
