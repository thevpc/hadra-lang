package net.thevpc.hl.test;

import net.hl.compiler.index.HIndexedClass;
import net.hl.compiler.index.HIndexedMethod;
import net.hl.compiler.index.HIndexerImpl;
import net.thevpc.jeep.core.JIndexQuery;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.stream.Collectors;

/**
 * The platform classes are discovered through the Jeep type repository and decoded on demand,
 * so the running JDK (any version) and another JDK on disk are both usable.
 */
public class TestLazySdkIndex {
    @Test
    public void runningJdkIsKnownByPackageAndDecodedOnDemand() {
        HIndexerImpl ii = new HIndexerImpl(null);
        int packages = ii.indexSDK(null, true, null);
        Assertions.assertTrue(packages > 100, "packages: " + packages);
        Assertions.assertNotNull(ii.searchPackage("java.util"));
        Assertions.assertNotNull(ii.searchPackage("java"), "parent packages are indexed too");

        // nothing is decoded yet
        Assertions.assertEquals(0, ii.searchTypes().size());
        HIndexedClass string = ii.searchType("java.lang.String");
        Assertions.assertNotNull(string);
        Assertions.assertEquals("java.lang", string.getPackageName());
        Assertions.assertTrue(string.getSource().startsWith("jrt:") || string.getSource().endsWith("rt.jar"), string.getSource());
        Assertions.assertEquals(1, ii.searchTypes().size(), "only the class that was asked for");
        Assertions.assertEquals(1, ii.searchMethods("java.lang.String", "length", false).size());
        Assertions.assertNull(ii.searchType("java.lang.NoSuchClass"));
    }

    @Test
    public void nestedClassesUseTheCanonicalIndexNames() {
        HIndexerImpl ii = new HIndexerImpl(null);
        ii.indexSDK(null, true, null);
        HIndexedClass entry = ii.searchType("java.util.Map.Entry");
        Assertions.assertNotNull(entry);
        Assertions.assertEquals("java.util.Map", entry.getDeclaringType());
        Assertions.assertEquals("Map.Entry", entry.getSimpleName2());
    }

    @Test
    public void packageAndPrefixQueriesDecodeTheirClasses() {
        HIndexerImpl ii = new HIndexerImpl(null);
        ii.indexSDK(null, true, null);
        java.util.Set<String> inLang = ii.searchTypes(new JIndexQuery().whereEq("package", "java.lang")).stream()
                .map(HIndexedClass::getFullName).collect(Collectors.toSet());
        Assertions.assertTrue(inLang.contains("java.lang.Integer") && inLang.contains("java.lang.Number"));
        Assertions.assertTrue(inLang.contains("java.lang.Thread.State"), "nested classes belong to the package too");
        Assertions.assertFalse(inLang.contains("java.util.List"));
        int below = ii.searchTypes(new JIndexQuery().whereEq("packages", "java.util")).size();
        Assertions.assertTrue(below > 400, "java.util and below: " + below);
    }

    @Test
    public void asking_twice_does_not_decode_twice_and_force_rebuilds() {
        HIndexerImpl ii = new HIndexerImpl(null);
        Assertions.assertTrue(ii.indexSDK(null, false, null) > 0);
        Assertions.assertEquals(0, ii.indexSDK(null, false, null), "already known");
        ii.searchType("java.lang.Object");
        int before = ii.searchTypes().size();
        ii.searchType("java.lang.Object");
        Assertions.assertEquals(before, ii.searchTypes().size());
        Assertions.assertTrue(ii.indexSDK(null, true, null) > 0, "forced");
        Assertions.assertNotNull(ii.searchType("java.lang.Object"));
    }

    /** the point of the work: a JDK other than the one that is running */
    @Test
    public void anotherJdkOnDisk() {
        File jdk8 = new File("/usr/lib64/jvm/java-1.8.0-openjdk");
        Assumptions.assumeTrue(new File(jdk8, "lib/rt.jar").isFile() || new File(jdk8, "jre/lib/rt.jar").isFile());
        HIndexerImpl ii = new HIndexerImpl(null);
        Assertions.assertTrue(ii.indexSDK(jdk8.getPath(), true, null) > 100);
        HIndexedClass enc = ii.searchType("sun.misc.BASE64Encoder");
        Assertions.assertNotNull(enc, "a class that only JDK 8 has");
        Assertions.assertTrue(enc.getSource().endsWith("rt.jar"), enc.getSource());
        Assertions.assertTrue(java.util.Arrays.asList(enc.getSuperTypes()).contains("sun.misc.CharacterEncoder"));
        Assertions.assertTrue(ii.searchMethods("sun.misc.BASE64Encoder", "encodeAtom", false).size() >= 1);
    }

    @Test
    public void unknownSdkHomeIsReportedClearly() {
        HIndexerImpl ii = new HIndexerImpl(null);
        net.thevpc.jeep.JParseException e = Assertions.assertThrows(net.thevpc.jeep.JParseException.class,
                () -> ii.indexSDK("/no/such/jdk", true, null));
        Assertions.assertTrue(e.getMessage().contains("/no/such/jdk"), e.getMessage());
    }
}
