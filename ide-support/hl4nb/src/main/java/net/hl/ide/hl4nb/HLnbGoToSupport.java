package net.hl.ide.hl4nb;

import java.util.List;
import net.hl.lsp.HadraFormatSupport;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Position;
import net.hl.lsp.api.TextDocument;
import org.openide.filesystems.FileObject;

/** Compiler-backed go to definition / type definition / implementation. */
public final class HLnbGoToSupport {

    public enum Mode {
        DEFINITION,
        TYPE_DEFINITION,
        IMPLEMENTATION
    }

    private HLnbGoToSupport() {
    }

    public static Location resolve(FileObject file, int offset, Mode mode) {
        if (!HLnbDocuments.isHadra(file) || mode == null) {
            return null;
        }
        try {
            TextDocument document = HLnbDocuments.snapshot(file);
            HLnbDocuments.syncOpenDocuments(document);
            Position position = document.positionAt(Math.max(0, Math.min(offset, document.length())));
            HadraFormatSupport support = new HadraFormatSupport();
            List<Location> locations;
            switch (mode) {
                case DEFINITION:
                    locations = support.definition(document, position);
                    break;
                case TYPE_DEFINITION:
                    locations = support.typeDefinitions(document, position);
                    break;
                case IMPLEMENTATION:
                    locations = support.implementations(document, position);
                    break;
                default:
                    locations = List.of();
            }
            return locations == null || locations.isEmpty() ? null : locations.get(0);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
