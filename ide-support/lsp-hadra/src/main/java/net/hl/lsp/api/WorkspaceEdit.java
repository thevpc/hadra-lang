package net.hl.lsp.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WorkspaceEdit {

    private final Map<String, List<TextEdit>> changes;
    private final Map<String, String> fileRenames;

    public WorkspaceEdit(Map<String, List<TextEdit>> changes) {
        this(changes, null);
    }

    /**
     * @param fileRenames old file uri to new file uri; applied after the text edits
     *                    (text edits are expressed against the old uris)
     */
    public WorkspaceEdit(Map<String, List<TextEdit>> changes, Map<String, String> fileRenames) {
        Map<String, List<TextEdit>> copy = new LinkedHashMap<>();
        if (changes != null) {
            for (Map.Entry<String, List<TextEdit>> e : changes.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
                }
            }
        }
        this.changes = Collections.unmodifiableMap(copy);
        this.fileRenames = fileRenames == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(fileRenames));
    }

    public Map<String, List<TextEdit>> changes() {
        return changes;
    }

    public Map<String, String> fileRenames() {
        return fileRenames;
    }
}
