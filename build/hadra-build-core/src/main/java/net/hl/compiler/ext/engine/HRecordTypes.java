package net.hl.compiler.ext.engine;

import net.hl.compiler.ext.*;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The types the backend emits as Java records (`@value`), by full name. A record keeps its components private, so the code that reads
 * `m.cents` from another class must call `m.cents()`: the generator asks here. Every type of a compilation is marked (or unmarked)
 * by the transform stage before the generator runs.
 */
public final class HRecordTypes {
    private static final Set<String> RECORDS = ConcurrentHashMap.newKeySet();

    private HRecordTypes() {
    }

    public static void mark(String fullName, boolean record) {
        if (fullName == null) {
            return;
        }
        if (record) {
            RECORDS.add(fullName);
        } else {
            RECORDS.remove(fullName);
        }
    }

    public static boolean isRecord(String fullName) {
        return fullName != null && RECORDS.contains(fullName);
    }
}
