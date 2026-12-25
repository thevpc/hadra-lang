package net.thevpc.hl.test;

import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Parser termination (SPEC 20.11): mutated versions of every example must be parsed in bounded
 * time, whatever they say. Mutations are seeded, so a failure names an input that reproduces it.
 */
public class TestParserFuzz {
    private static final String PUNCT = "{}()[],;:.=+-*/<>!?\"'@#$%&|^~\\`";

    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    static List<String> corpus() throws IOException {
        List<String> out = new ArrayList<String>();
        try (Stream<Path> s = Files.walk(Paths.get("src/test/resources"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".hl")).sorted().collect(Collectors.toList())) {
                out.add(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    static String mutate(String src, Random r) {
        if (src.isEmpty()) {
            return src;
        }
        StringBuilder sb = new StringBuilder(src);
        int edits = 1 + r.nextInt(3);
        for (int e = 0; e < edits && sb.length() > 0; e++) {
            int pos = r.nextInt(sb.length());
            switch (r.nextInt(5)) {
                case 0:
                    sb.setLength(pos);                                  // truncate
                    break;
                case 1:
                    sb.deleteCharAt(pos);                               // delete a character
                    break;
                case 2:
                    sb.insert(pos, sb.charAt(pos));                     // duplicate a character
                    break;
                case 3:
                    sb.insert(pos, PUNCT.charAt(r.nextInt(PUNCT.length())));   // insert punctuation
                    break;
                default: {
                    int end = Math.min(sb.length(), pos + 1 + r.nextInt(40));
                    sb.delete(pos, end);                                // delete a run
                }
            }
        }
        return sb.toString();
    }

    /** @return the inputs that did not finish within the limit */
    static List<String> hangs(List<String> inputs, long limitMillis, int stopAfter) {
        ExecutorService pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fuzz-parse");
            t.setDaemon(true);
            return t;
        });
        List<String> hung = new ArrayList<String>();
        for (String in : inputs) {
            Future<?> f = pool.submit(() -> TestHelper.parseOnlyText(null, in));
            try {
                f.get(limitMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                hung.add(in);
                f.cancel(true);
                if (hung.size() >= stopAfter) {
                    break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ExecutionException e) {
                // an exception is an acceptable way to reject an input; only hangs are failures here
            }
        }
        return hung;
    }

    @Test
    public void mutatedExamplesAlwaysTerminate() throws IOException {
        Random r = new Random(Long.getLong("fuzz.seed", 20261224L));
        int mutations = Integer.getInteger("fuzz.mutations", 12);
        List<String> inputs = new ArrayList<String>();
        for (String src : corpus()) {
            inputs.add(src);
            for (int i = 0; i < mutations; i++) {
                inputs.add(mutate(src, r));
            }
        }
        Collections.shuffle(inputs, r);
        List<String> hung = hangs(inputs, Long.getLong("fuzz.limitMillis", 5000L), 5);
        if (!hung.isEmpty()) {
            Path out = Paths.get("target/parser-hangs.txt");
            Files.createDirectories(out.getParent());
            Files.write(out, String.join("\n=====\n", hung).getBytes(StandardCharsets.UTF_8));
        }
        Assertions.assertEquals(0, hung.size(), "inputs that did not terminate (saved in target/parser-hangs.txt), first: "
                + (hung.isEmpty() ? "" : hung.get(0).substring(0, Math.min(300, hung.get(0).length()))));
    }
}
