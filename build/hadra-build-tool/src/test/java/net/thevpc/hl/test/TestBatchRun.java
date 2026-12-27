package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.*;

/** scratch: runs every .hl of -Dbatch.dir (60 s each) and prints one summary block per file */
public class TestBatchRun {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    @Test
    public void batch() throws Exception {
        String dir = System.getProperty("batch.dir");
        if (dir == null) {
            return;
        }
        File[] files = new File(dir).listFiles((d, n) -> n.endsWith(".hl"));
        Arrays.sort(files);
        ExecutorService ex = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        });
        for (File f : files) {
            String text = new String(Files.readAllBytes(f.toPath()));
            Future<RunHelper.Result> fut = ex.submit(() -> RunHelper.run(text));
            try {
                RunHelper.Result r = fut.get(60, TimeUnit.SECONDS);
                StringBuilder detail = new StringBuilder();
                for (String line : r.errors.split("\n")) {
                    if (line.contains("ERROR")) {
                        detail.append(line.trim()).append(" | ");
                    }
                }
                detail.append(" javac=").append(r.javaDiagnostics).append(" thrown=").append(r.thrown);
                System.out.println("BATCH " + f.getName() + " ok=" + r.ok() + " stdout=" + r.stdout.replace("\n", "\\n") + (r.ok() ? "" : " :: " + detail.toString().replaceAll("\\s+", " ")));
            } catch (TimeoutException t) {
                System.out.println("BATCH " + f.getName() + " TIMEOUT");
                fut.cancel(true);
            } catch (Exception e) {
                System.out.println("BATCH " + f.getName() + " EXC " + e);
            }
        }
    }
}
