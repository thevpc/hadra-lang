package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.*;

/** scratch: -Dshow.files=a.hl,b.hl prints the generated Java and the program output of each file (all files = one project) */
public class TestShowJava {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @Test
    public void show() throws Exception {
        String files = System.getProperty("show.files");
        if (files == null) return;
        String[] fs = files.split(",");
        String[] src = new String[fs.length];
        for (int i = 0; i < fs.length; i++) {
            src[i] = new String(Files.readAllBytes(Paths.get(fs[i])));
        }
        if (System.getProperty("show.rewrite") != null) {
            System.out.println("REWRITE-BEGIN\n" + net.hl.compiler.parser.HDialectV1.rewrite(src[0]) + "\nREWRITE-END");
        }
        if (System.getProperty("show.expand") != null) {
            System.out.println("EXPAND-BEGIN\n" + String.join("\n=====\n", net.hl.compiler.stages.HStage01Parser.preprocessSourceTexts(java.util.Arrays.asList(src), null)) + "\nEXPAND-END");
        }
        RunHelper.Result r = RunHelper.runSources(src);
        System.out.println("SHOW-BEGIN\nhlErrors=" + r.hlErrors + " javac=" + r.javaDiagnostics + " thrown=" + r.thrown + "\nERRORS:\n" + r.errors + "\nstdout=" + r.stdout + "\n" + r.generatedJava + "\nSHOW-END");
        if (r.thrown != null) {
            r.thrown.printStackTrace(System.out);
        }
    }
}
