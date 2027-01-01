package net.hl.ide.hl4nb.refactor;

import java.io.File;
import java.nio.file.Path;
import net.hl.lsp.HadraProjectState;
import org.netbeans.modules.refactoring.spi.SimpleRefactoringElementImplementation;
import org.openide.filesystems.FileObject;
import org.openide.text.PositionBounds;
import org.openide.util.Lookup;

/** One row of a Find Usages result. */
public final class HLnbUsageElement extends SimpleRefactoringElementImplementation {

    private final FileObject file;
    private final PositionBounds bounds;
    private final String displayLine;
    private final String text;

    public HLnbUsageElement(FileObject file, PositionBounds bounds, String displayLine, String text) {
        this.file = file;
        this.bounds = bounds;
        this.displayLine = displayLine == null ? "" : displayLine;
        this.text = text == null ? "" : text;
    }

    @Override
    public String getText() {
        return text;
    }

    @Override
    public String getDisplayText() {
        return displayLine;
    }

    @Override
    public void performChange() {
        // query only
    }

    @Override
    public Lookup getLookup() {
        return Lookup.EMPTY;
    }

    @Override
    public FileObject getParentFile() {
        return file;
    }

    @Override
    public PositionBounds getPosition() {
        return bounds;
    }
}
