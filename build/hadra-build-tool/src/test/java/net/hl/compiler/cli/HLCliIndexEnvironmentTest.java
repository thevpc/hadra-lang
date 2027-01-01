package net.hl.compiler.cli;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public class HLCliIndexEnvironmentTest {
    @Test
    public void indexMetadataSuppliesDefaultEnvironment() throws Exception {
        String json = "{\n  \"imports\": [\"java.util.*\", \"java.util.concurrent.*\"],\n"
                + "  \"syntax\": [\"query\", \"my.org:zap#2.1\"],\n"
                + "  \"environment\": [\"def import ignored.*;\"]\n}";
        List<String> env = HLCli.readIndexEnvironment(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        Assertions.assertEquals(Arrays.asList("def import java.util.*;", "def import java.util.concurrent.*;",
                "def syntax query;", "def syntax my.org:zap#2.1;"), env);
    }
}
